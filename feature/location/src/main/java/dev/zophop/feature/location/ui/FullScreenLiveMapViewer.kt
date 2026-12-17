package dev.zophop.feature.location.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.zophop.data.LiveLocationMode
import dev.zophop.feature.location.map.MapLibreStyleConfig
import kotlinx.coroutines.delay
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("LongParameterList", "LongMethod")
@Composable
fun FullScreenLiveMapViewer(
    title: String,
    latitude: Double,
    longitude: Double,
    accuracyMeters: Float,
    updatedAtMs: Long,
    mode: String,
    isLiveActive: Boolean,
    isOutgoing: Boolean,
    isApproximate: Boolean,
    expiresAtMs: Long,
    styleConfig: MapLibreStyleConfig,
    markerTitle: String = title,
    markerAvatarUri: String = "",
    markerPeerId: String = "",
    onDismiss: () -> Unit,
    onRefreshNow: (() -> Unit)? = null,
    onStopSharing: (() -> Unit)? = null,
    onSendWatchHeartbeat: ((isStart: Boolean) -> Unit)? = null,
    onSendWatchStop: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    var followTarget by remember { mutableStateOf(true) }
    var recenterTrigger by remember { mutableStateOf(0) }
    var isRefreshingNow by remember { mutableStateOf(false) }
    val latestWatchHeartbeat by rememberUpdatedState(onSendWatchHeartbeat)
    val latestWatchStop by rememberUpdatedState(onSendWatchStop)

    LaunchedEffect(updatedAtMs) {
        isRefreshingNow = false
    }

    LaunchedEffect(isRefreshingNow) {
        if (isRefreshingNow) {
            delay(15_000L)
            isRefreshingNow = false
        }
    }

    LaunchedEffect(isLiveActive, isOutgoing) {
        if (isLiveActive && !isOutgoing && latestWatchHeartbeat != null) {
            latestWatchHeartbeat?.invoke(true)
            while (true) {
                delay(30_000L)
                latestWatchHeartbeat?.invoke(false)
            }
        }
    }

    DisposableEffect(isLiveActive, isOutgoing) {
        onDispose {
            if (isLiveActive && !isOutgoing) {
                latestWatchStop?.invoke()
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties =
            DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
    ) {
        Scaffold(
            modifier =
                Modifier
                    .fillMaxSize()
                    .testTag("full_screen_live_map_viewer"),
            topBar = {
                TopAppBar(
                    modifier = Modifier.statusBarsPadding(),
                    title = {
                        Column {
                            Text(
                                text = title.ifBlank { "Live Location" },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            val badgeText =
                                formatLiveBadgeText(
                                    mode = mode,
                                    isLiveActive = isLiveActive,
                                    expiresAtMs = expiresAtMs,
                                )
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelSmall,
                                color =
                                    if (isLiveActive) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, contentDescription = "Close map")
                        }
                    },
                )
            },
            bottomBar = {
                Surface(
                    tonalElevation = 3.dp,
                    shadowElevation = 8.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val ageLabel = formatRelativeUpdateTime(updatedAtMs)
                        val precisionLabel =
                            if (isApproximate) {
                                "Approximate (~1 km)"
                            } else if (accuracyMeters > 0f) {
                                "Accuracy ±${accuracyMeters.toInt()} m"
                            } else {
                                "Exact"
                            }
                        Text(
                            text =
                                buildString {
                                    append(String.format(Locale.US, "%.5f, %.5f", latitude, longitude))
                                    append(" • ")
                                    append(precisionLabel)
                                    if (ageLabel.isNotBlank()) {
                                        append(" • Updated ")
                                        append(ageLabel)
                                    }
                                },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val geoUri =
                                        Uri.parse(
                                            String.format(
                                                Locale.US,
                                                "geo:%f,%f?q=%f,%f(%s)",
                                                latitude,
                                                longitude,
                                                latitude,
                                                longitude,
                                                Uri.encode(title.ifBlank { "Location" }),
                                            ),
                                        )
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, geoUri))
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                shape = MaterialTheme.shapes.large,
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.padding(end = 6.dp),
                                )
                                Text("Open in Maps")
                            }

                            if (isOutgoing && isLiveActive && onStopSharing != null) {
                                Button(
                                    onClick = onStopSharing,
                                    colors =
                                        ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.error,
                                            contentColor = MaterialTheme.colorScheme.onError,
                                        ),
                                    modifier =
                                        Modifier
                                            .weight(1f)
                                            .testTag("live_map_stop_button"),
                                    shape = MaterialTheme.shapes.large,
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Stop,
                                        contentDescription = null,
                                        modifier = Modifier.padding(end = 6.dp),
                                    )
                                    Text("Stop sharing")
                                }
                            } else if (onRefreshNow != null && !isOutgoing && isLiveActive) {
                                Button(
                                    onClick = {
                                        isRefreshingNow = true
                                        onRefreshNow()
                                    },
                                    enabled = !isRefreshingNow,
                                    modifier =
                                        Modifier
                                            .weight(1f)
                                            .testTag("live_map_refresh_button"),
                                    shape = MaterialTheme.shapes.large,
                                ) {
                                    if (isRefreshingNow) {
                                        CircularProgressIndicator(
                                            modifier =
                                                Modifier
                                                    .padding(end = 6.dp)
                                                    .size(16.dp),
                                            strokeWidth = 2.dp,
                                        )
                                        Text("Refreshing…")
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.Refresh,
                                            contentDescription = null,
                                            modifier = Modifier.padding(end = 6.dp),
                                        )
                                        Text("Refresh now")
                                    }
                                }
                            }
                        }
                    }
                }
            },
        ) { innerPadding ->
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
            ) {
                MapLibreLocationView(
                    latitude = latitude,
                    longitude = longitude,
                    accuracyMeters = accuracyMeters,
                    styleConfig = styleConfig,
                    modifier = Modifier.fillMaxSize(),
                    interactive = true,
                    followTarget = followTarget,
                    recenterTrigger = recenterTrigger,
                    isLiveActive = isLiveActive,
                    markerTitle = markerTitle,
                    markerAvatarUri = markerAvatarUri,
                    markerPeerId = markerPeerId,
                )

                FilledTonalIconButton(
                    onClick = {
                        followTarget = true
                        recenterTrigger++
                    },
                    modifier =
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(16.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.MyLocation,
                        contentDescription = "Center on location",
                    )
                }
            }
        }
    }
}

fun formatLiveBadgeText(
    mode: String,
    isLiveActive: Boolean,
    expiresAtMs: Long,
    nowMs: Long = System.currentTimeMillis(),
): String {
    if (!isLiveActive) return "Sharing ended"
    if (mode == LiveLocationMode.ALWAYS) return "ALWAYS SHARING"
    if (expiresAtMs <= 0L) return "LIVE"
    val remainingMs = (expiresAtMs - nowMs).coerceAtLeast(0L)
    if (remainingMs == 0L) return "Sharing ended"
    val mins = (remainingMs / 60_000L).toInt().coerceAtLeast(1)
    return if (mins >= 60) {
        val hrs = mins / 60
        val remMins = mins % 60
        if (remMins == 0) "LIVE • ${hrs}h left" else "LIVE • ${hrs}h ${remMins}m left"
    } else {
        "LIVE • ${mins}m left"
    }
}

private fun formatRelativeUpdateTime(updatedAtMs: Long): String {
    if (updatedAtMs <= 0L) return ""
    val diffSec = ((System.currentTimeMillis() - updatedAtMs) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 10 -> "just now"
        diffSec < 60 -> "${diffSec}s ago"
        diffSec < 3600 -> "${diffSec / 60}m ago"
        else -> "${diffSec / 3600}h ago"
    }
}
