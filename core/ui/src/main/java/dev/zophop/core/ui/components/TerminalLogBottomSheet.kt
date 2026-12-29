package dev.zophop.core.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay

enum class TerminalLogLevel {
    COMMAND,
    INFO,
    STDOUT,
    SUCCESS,
    WARN,
    ERROR,
}

enum class TerminalProtocol(
    val badge: String
) {
    PING("PING"),
    P2P_PING("P2P-PING"),
    SMTP("SMTP"),
    HTTP("HTTP"),
    HTTPS("HTTPS"),
    WSS("WSS"),
    TCP("TCP"),
    TELEGRAM("TELEGRAM"),
    CUSTOM("CLI"),
}

data class TerminalLogLine(
    val text: String,
    val level: TerminalLogLevel = TerminalLogLevel.STDOUT,
    val prefix: String? = null,
)

data class TerminalStatItem(
    val label: String,
    val value: String,
    val level: TerminalLogLevel = TerminalLogLevel.STDOUT,
)

private val TermBg = Color(0xFF0D1117)
private val TermChromeBg = Color(0xFF161B22)
private val TermBorder = Color(0xFF30363D)
private val TermMuted = Color(0xFF8B949E)
private val TermText = Color(0xFFE6EDF3)
private val TermGreen = Color(0xFF4ADE80)
private val TermRed = Color(0xFFF87171)
private val TermAmber = Color(0xFFFBBF24)
private val TermBlue = Color(0xFF60A5FA)

private val DotRed = Color(0xFFFF5F56)
private val DotYellow = Color(0xFFFFBD2E)
private val DotGreen = Color(0xFF27C93F)

/**
 * Full-screen terminal-styled bottom sheet for streaming protocol diagnostics,
 * credential healthchecks, SMTP/HTTP probes, and P2P/ICMP ping sessions.
 */
@Composable
fun TerminalLogBottomSheet(
    title: String,
    subtitle: String? = null,
    protocol: TerminalProtocol = TerminalProtocol.CUSTOM,
    commandLine: String? = null,
    entries: List<TerminalLogLine>,
    isRunning: Boolean,
    activeLineText: String? = null,
    statusBadge: Pair<Boolean, String>? = null,
    stats: List<TerminalStatItem> = emptyList(),
    footerHint: String? = null,
    runAgainLabel: String = "Run Again",
    onStop: (() -> Unit)? = null,
    onRunAgain: (() -> Unit)? = null,
    onClear: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    headerControls: (@Composable () -> Unit)? = null,
) {
    var animateIn by remember { mutableStateOf(false) }
    var copiedJustNow by remember { mutableStateOf(false) }
    val scrollState = rememberScrollState()
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(Unit) {
        animateIn = true
    }

    LaunchedEffect(copiedJustNow) {
        if (copiedJustNow) {
            delay(1800)
            copiedJustNow = false
        }
    }

    LaunchedEffect(entries.size, activeLineText) {
        scrollState.animateScrollTo(scrollState.maxValue)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties =
            DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
                dismissOnBackPress = true,
                dismissOnClickOutside = false,
            ),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.6f))
                    .imePadding(),
        ) {
            AnimatedVisibility(
                visible = animateIn,
                enter =
                    slideInVertically(
                        initialOffsetY = { it },
                        animationSpec = tween(260),
                    ),
                exit =
                    slideOutVertically(
                        targetOffsetY = { it },
                        animationSpec = tween(220),
                    ),
                modifier = Modifier.fillMaxSize(),
            ) {
                Surface(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .statusBarsPadding(),
                    shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
                    color = TermBg,
                ) {
                    Column(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .navigationBarsPadding(),
                    ) {
                        TerminalWindowChromeBar(
                            title = title,
                            subtitle = subtitle,
                            protocol = protocol,
                            isRunning = isRunning,
                            statusBadge = statusBadge,
                            onDismiss = onDismiss,
                        )

                        if (headerControls != null) {
                            Surface(
                                color = TermChromeBg,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Box(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 8.dp),
                                ) {
                                    headerControls()
                                }
                            }
                        }

                        HorizontalDivider(color = TermBorder, thickness = 1.dp)

                        // Main scrollable terminal viewport
                        Box(
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .background(TermBg)
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                        ) {
                            SelectionContainer {
                                Column(
                                    modifier =
                                        Modifier
                                            .fillMaxSize()
                                            .verticalScroll(scrollState),
                                    verticalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    if (!commandLine.isNullOrBlank()) {
                                        Text(
                                            text = "$ $commandLine",
                                            color = TermBlue,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }

                                    if (entries.isEmpty() && !isRunning) {
                                        Text(
                                            text = "(no output)",
                                            color = TermMuted,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 12.sp,
                                        )
                                    }

                                    entries.forEach { entry ->
                                        val lineColor = levelColor(entry.level)
                                        val formatted =
                                            if (entry.prefix.isNullOrBlank()) {
                                                entry.text
                                            } else {
                                                "${entry.prefix} ${entry.text}"
                                            }
                                        Text(
                                            text = formatted,
                                            color = lineColor,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 12.sp,
                                            lineHeight = 18.sp,
                                            fontWeight =
                                                if (entry.level == TerminalLogLevel.SUCCESS || entry.level == TerminalLogLevel.ERROR) {
                                                    FontWeight.SemiBold
                                                } else {
                                                    FontWeight.Normal
                                                },
                                        )
                                    }

                                    if (isRunning) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier.padding(top = 4.dp),
                                        ) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(12.dp),
                                                strokeWidth = 2.dp,
                                                color = TermBlue,
                                            )
                                            Text(
                                                text = activeLineText ?: "Running...",
                                                color = TermText,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 12.sp,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (stats.isNotEmpty()) {
                            HorizontalDivider(color = TermBorder, thickness = 1.dp)
                            TerminalStatsBar(stats = stats)
                        }

                        if (!footerHint.isNullOrBlank()) {
                            Surface(
                                color = TermChromeBg,
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 6.dp)
                                        .border(1.dp, TermBorder, RoundedCornerShape(10.dp)),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Text(
                                    text = footerHint,
                                    color = TermMuted,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(10.dp),
                                )
                            }
                        }

                        HorizontalDivider(color = TermBorder, thickness = 1.dp)

                        TerminalActionBar(
                            isRunning = isRunning,
                            hasEntries = entries.isNotEmpty(),
                            copiedJustNow = copiedJustNow,
                            runAgainLabel = runAgainLabel,
                            onStop = onStop,
                            onRunAgain = onRunAgain,
                            onCopy = {
                                val fullText =
                                    buildString {
                                        if (!commandLine.isNullOrBlank()) {
                                            appendLine("$ $commandLine")
                                        }
                                        entries.forEach { e ->
                                            if (e.prefix.isNullOrBlank()) {
                                                appendLine(e.text)
                                            } else {
                                                appendLine("${e.prefix} ${e.text}")
                                            }
                                        }
                                    }.trimEnd()
                                clipboard.setText(AnnotatedString(fullText))
                                copiedJustNow = true
                            },
                            onClear = onClear,
                            onDismiss = onDismiss,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TerminalWindowChromeBar(
    title: String,
    subtitle: String?,
    protocol: TerminalProtocol,
    isRunning: Boolean,
    statusBadge: Pair<Boolean, String>?,
    onDismiss: () -> Unit,
) {
    Surface(
        color = TermChromeBg,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Subtle drag/sheet pill
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier =
                        Modifier
                            .width(36.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(TermBorder),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // macOS-style terminal traffic lights
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier =
                            Modifier
                                .size(11.dp)
                                .clip(CircleShape)
                                .background(DotRed),
                    )
                    Box(
                        modifier =
                            Modifier
                                .size(11.dp)
                                .clip(CircleShape)
                                .background(DotYellow),
                    )
                    Box(
                        modifier =
                            Modifier
                                .size(11.dp)
                                .clip(CircleShape)
                                .background(DotGreen),
                    )
                }

                // Protocol badge
                Surface(
                    color = TermBlue.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.border(1.dp, TermBlue.copy(alpha = 0.45f), RoundedCornerShape(6.dp)),
                ) {
                    Text(
                        text = protocol.badge,
                        color = TermBlue,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        color = TermText,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            color = TermMuted,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (isRunning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = TermBlue,
                    )
                } else if (statusBadge != null) {
                    val (ok, label) = statusBadge
                    val badgeColor = if (ok) TermGreen else TermRed
                    Surface(
                        color = badgeColor.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.border(1.dp, badgeColor.copy(alpha = 0.5f), RoundedCornerShape(6.dp)),
                    ) {
                        Text(
                            text = label,
                            color = badgeColor,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        )
                    }
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(30.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close terminal",
                        tint = TermMuted,
                    )
                }
            }
        }
    }
}

@Composable
private fun TerminalStatsBar(stats: List<TerminalStatItem>) {
    Surface(
        color = TermChromeBg,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            stats.forEach { item ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = item.label,
                        color = TermMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = item.value,
                        color = levelColor(item.level),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun TerminalActionBar(
    isRunning: Boolean,
    hasEntries: Boolean,
    copiedJustNow: Boolean,
    runAgainLabel: String,
    onStop: (() -> Unit)?,
    onRunAgain: (() -> Unit)?,
    onCopy: () -> Unit,
    onClear: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    Surface(
        color = TermChromeBg,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (isRunning && onStop != null) {
                Button(
                    onClick = onStop,
                    colors = ButtonDefaults.buttonColors(containerColor = TermRed, contentColor = Color.Black),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Stop", fontFamily = FontFamily.Monospace, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            } else if (!isRunning && onRunAgain != null) {
                Button(
                    onClick = onRunAgain,
                    colors = ButtonDefaults.buttonColors(containerColor = TermBlue, contentColor = Color.Black),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(runAgainLabel, fontFamily = FontFamily.Monospace, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }

            if (hasEntries) {
                TextButton(
                    onClick = onCopy,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Icon(
                        imageVector = if (copiedJustNow) Icons.Default.Check else Icons.Default.ContentCopy,
                        contentDescription = "Copy logs",
                        tint = if (copiedJustNow) TermGreen else TermText,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (copiedJustNow) "Copied" else "Copy",
                        color = if (copiedJustNow) TermGreen else TermText,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                    )
                }

                if (onClear != null && !isRunning) {
                    TextButton(
                        onClick = onClear,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = "Clear logs",
                            tint = TermMuted,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "Clear",
                            color = TermMuted,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                        )
                    }
                }
            }

            Spacer(Modifier.weight(1f))

            OutlinedButton(
                onClick = onDismiss,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text(
                    text = "Close",
                    color = TermText,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                )
            }
        }
    }
}

private fun levelColor(level: TerminalLogLevel): Color =
    when (level) {
        TerminalLogLevel.COMMAND -> TermBlue
        TerminalLogLevel.INFO -> TermMuted
        TerminalLogLevel.STDOUT -> TermText
        TerminalLogLevel.SUCCESS -> TermGreen
        TerminalLogLevel.WARN -> TermAmber
        TerminalLogLevel.ERROR -> TermRed
    }
