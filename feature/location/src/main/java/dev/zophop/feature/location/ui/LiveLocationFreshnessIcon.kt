package dev.zophop.feature.location.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private const val AGE_TICK_INTERVAL_MS = 15_000L
private const val MILLIS_PER_SECOND = 1_000L
private const val SECONDS_PER_MINUTE = 60L
private const val SECONDS_PER_HOUR = 3_600L
private const val SECONDS_PER_DAY = 86_400L
private const val MAX_DISPLAY_DAYS = 7L
private const val FRESH_THRESHOLD_SECONDS = 120L

enum class LocationFreshnessTier {
    FRESH,
    RECENT,
    AGING,
    STALE,
}

fun formatCompactLocationAge(
    updatedAtMs: Long,
    nowMs: Long = System.currentTimeMillis(),
): String {
    if (updatedAtMs <= 0L) return "∞"
    val diffSec = ((nowMs - updatedAtMs) / MILLIS_PER_SECOND).coerceAtLeast(0L)
    return when {
        diffSec < SECONDS_PER_MINUTE -> "${diffSec}s"
        diffSec < SECONDS_PER_HOUR -> "${diffSec / SECONDS_PER_MINUTE}m"
        diffSec < SECONDS_PER_DAY -> "${diffSec / SECONDS_PER_HOUR}h"
        diffSec < MAX_DISPLAY_DAYS * SECONDS_PER_DAY -> "${diffSec / SECONDS_PER_DAY}d"
        else -> "∞"
    }
}

fun resolveLocationFreshnessTier(
    updatedAtMs: Long,
    nowMs: Long = System.currentTimeMillis(),
): LocationFreshnessTier {
    if (updatedAtMs <= 0L) return LocationFreshnessTier.STALE
    val diffSec = ((nowMs - updatedAtMs) / MILLIS_PER_SECOND).coerceAtLeast(0L)
    return when {
        diffSec < FRESH_THRESHOLD_SECONDS -> LocationFreshnessTier.FRESH
        diffSec < SECONDS_PER_HOUR -> LocationFreshnessTier.RECENT
        diffSec < SECONDS_PER_DAY -> LocationFreshnessTier.AGING
        else -> LocationFreshnessTier.STALE
    }
}

@Suppress("MagicNumber")
@Composable
fun LiveLocationFreshnessIcon(
    updatedAtMs: Long,
    modifier: Modifier = Modifier,
    containerHeight: Dp = 24.dp,
    iconSize: Dp = 22.dp,
    contentDescription: String = "View live location on map",
) {
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(updatedAtMs) {
        nowMs = System.currentTimeMillis()
        while (true) {
            delay(AGE_TICK_INTERVAL_MS)
            nowMs = System.currentTimeMillis()
        }
    }

    val ageLabel = formatCompactLocationAge(updatedAtMs, nowMs)
    val tier = resolveLocationFreshnessTier(updatedAtMs, nowMs)
    val isDark = isSystemInDarkTheme()

    val (badgeBg, badgeFg, iconTint) =
        when (tier) {
            LocationFreshnessTier.FRESH ->
                if (isDark) {
                    Triple(Color(0xFF22C55E), Color(0xFF052E16), Color(0xFF4ADE80))
                } else {
                    Triple(Color(0xFF16A34A), Color.White, Color(0xFF16A34A))
                }
            LocationFreshnessTier.RECENT ->
                Triple(
                    MaterialTheme.colorScheme.primary,
                    MaterialTheme.colorScheme.onPrimary,
                    MaterialTheme.colorScheme.primary,
                )
            LocationFreshnessTier.AGING ->
                if (isDark) {
                    Triple(Color(0xFFFBBF24), Color(0xFF451A03), Color(0xFFFBBF24))
                } else {
                    Triple(Color(0xFFD97706), Color.White, Color(0xFFD97706))
                }
            LocationFreshnessTier.STALE ->
                Triple(
                    MaterialTheme.colorScheme.outline,
                    MaterialTheme.colorScheme.surface,
                    MaterialTheme.colorScheme.onSurfaceVariant,
                )
        }

    Box(
        modifier = modifier.height(containerHeight),
        contentAlignment = Alignment.CenterStart,
    ) {
        Icon(
            imageVector = Icons.Default.LocationOn,
            contentDescription = contentDescription,
            tint = iconTint,
            modifier =
                Modifier
                    .padding(end = 10.dp)
                    .size(iconSize),
        )
        Box(
            modifier =
                Modifier
                    .align(Alignment.BottomEnd)
                    .clip(RoundedCornerShape(999.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(1.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(badgeBg)
                    .border(0.5.dp, MaterialTheme.colorScheme.surface, RoundedCornerShape(999.dp))
                    .padding(horizontal = 3.5.dp, vertical = 0.5.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = ageLabel,
                style =
                    MaterialTheme.typography.labelSmall.copy(
                        fontSize = 8.sp,
                        lineHeight = 9.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                color = badgeFg,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}
