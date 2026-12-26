package dev.zophop.desktop

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.zophop.core.ui.LocalAppIsDark
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.LiveLocationMode
import dev.zophop.plugin.p2p.P2pPeerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.imageio.ImageIO
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan
import kotlin.time.Duration.Companion.milliseconds

private const val TILE_SIZE_PX = 256
private const val MIN_ZOOM = 4
private const val MAX_ZOOM = 18
private const val DEFAULT_ZOOM = 15
private const val PREVIEW_ZOOM = 15
private const val MAX_MEMORY_TILES = 180
private const val AGE_TICK_INTERVAL_MS = 15_000L
private const val MILLIS_PER_SECOND = 1_000L
private const val SECONDS_PER_MINUTE = 60L
private const val SECONDS_PER_HOUR = 3_600L
private const val SECONDS_PER_DAY = 86_400L
private const val MAX_DISPLAY_DAYS = 7L
private const val FRESH_THRESHOLD_SECONDS = 120L

enum class DesktopLocationFreshnessTier {
    FRESH,
    RECENT,
    AGING,
    STALE,
}

internal fun formatDesktopCompactLocationAge(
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

internal fun resolveDesktopLocationFreshnessTier(
    updatedAtMs: Long,
    nowMs: Long = System.currentTimeMillis(),
): DesktopLocationFreshnessTier {
    if (updatedAtMs <= 0L) return DesktopLocationFreshnessTier.STALE
    val diffSec = ((nowMs - updatedAtMs) / MILLIS_PER_SECOND).coerceAtLeast(0L)
    return when {
        diffSec < FRESH_THRESHOLD_SECONDS -> DesktopLocationFreshnessTier.FRESH
        diffSec < SECONDS_PER_HOUR -> DesktopLocationFreshnessTier.RECENT
        diffSec < SECONDS_PER_DAY -> DesktopLocationFreshnessTier.AGING
        else -> DesktopLocationFreshnessTier.STALE
    }
}

internal fun formatDesktopLiveBadgeText(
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

@Composable
internal fun DesktopLiveLocationFreshnessIcon(
    updatedAtMs: Long,
    modifier: Modifier = Modifier,
    containerHeight: Dp = 24.dp,
    iconSize: Dp = 22.dp,
) {
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(updatedAtMs) {
        nowMs = System.currentTimeMillis()
        while (true) {
            delay(AGE_TICK_INTERVAL_MS.milliseconds)
            nowMs = System.currentTimeMillis()
        }
    }

    val ageLabel = formatDesktopCompactLocationAge(updatedAtMs, nowMs)
    val tier = resolveDesktopLocationFreshnessTier(updatedAtMs, nowMs)
    val isDark = LocalAppIsDark.current ?: isSystemInDarkTheme()

    val (badgeBg, badgeFg, iconTint) =
        when (tier) {
            DesktopLocationFreshnessTier.FRESH ->
                if (isDark) {
                    Triple(Color(0xFF22C55E), Color(0xFF052E16), Color(0xFF4ADE80))
                } else {
                    Triple(Color(0xFF16A34A), Color.White, Color(0xFF16A34A))
                }
            DesktopLocationFreshnessTier.RECENT ->
                Triple(
                    MaterialTheme.colorScheme.primary,
                    MaterialTheme.colorScheme.onPrimary,
                    MaterialTheme.colorScheme.primary,
                )
            DesktopLocationFreshnessTier.AGING ->
                if (isDark) {
                    Triple(Color(0xFFFBBF24), Color(0xFF451A03), Color(0xFFFBBF24))
                } else {
                    Triple(Color(0xFFD97706), Color.White, Color(0xFFD97706))
                }
            DesktopLocationFreshnessTier.STALE ->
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
            contentDescription = "View live location on map",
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

internal object DesktopOsmTileCache {
    private val memoryCache = ConcurrentHashMap<String, ImageBitmap>()
    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val diskDir = File(System.getProperty("user.home"), ".zophop/map_tiles")

    fun getMemoryCached(
        z: Int,
        x: Int,
        y: Int,
    ): ImageBitmap? = memoryCache["$z/$x/$y"]

    suspend fun loadTile(
        z: Int,
        x: Int,
        y: Int,
    ): ImageBitmap? {
        val key = "$z/$x/$y"
        memoryCache[key]?.let { return it }
        if (!inFlight.add(key)) return null
        return withContext(Dispatchers.IO) {
            try {
                val diskFile = File(diskDir, "$z/$x/$y.png")
                val bytes =
                    if (diskFile.exists() && diskFile.length() > 0L) {
                        runCatching { diskFile.readBytes() }.getOrNull()
                    } else {
                        runCatching {
                            val url = URI("https://tile.openstreetmap.org/$z/$x/$y.png").toURL()
                            val conn =
                                url.openConnection().apply {
                                    connectTimeout = 5000
                                    readTimeout = 5000
                                    setRequestProperty("User-Agent", "ZopHopDesktop/1.0")
                                }
                            conn.getInputStream().use { it.readBytes() }.also { raw ->
                                diskFile.parentFile?.mkdirs()
                                diskFile.writeBytes(raw)
                            }
                        }.getOrNull()
                    } ?: return@withContext null

                val bitmap =
                    runCatching {
                        ImageIO.read(ByteArrayInputStream(bytes))?.toComposeImageBitmap()
                    }.getOrNull() ?: return@withContext null

                if (memoryCache.size >= MAX_MEMORY_TILES) {
                    val removeKey = memoryCache.keys().nextElement()
                    memoryCache.remove(removeKey)
                }
                memoryCache[key] = bitmap
                bitmap
            } finally {
                inFlight.remove(key)
            }
        }
    }
}

private fun latLngToWorldPixel(
    lat: Double,
    lng: Double,
    zoom: Int,
): Pair<Double, Double> {
    val safeLat = lat.coerceIn(-85.05112878, 85.05112878)
    val n = 2.0.pow(zoom.toDouble())
    val worldX = ((lng + 180.0) / 360.0) * n * TILE_SIZE_PX
    val latRad = safeLat * PI / 180.0
    val worldY = ((1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0) * n * TILE_SIZE_PX
    return worldX to worldY
}

private fun metersToPixels(
    meters: Float,
    latitude: Double,
    zoom: Int,
): Float {
    if (meters <= 0f) return 0f
    val metersPerPixel = 156543.03392 * cos(latitude * PI / 180.0) / 2.0.pow(zoom.toDouble())
    if (metersPerPixel <= 0.0) return 0f
    return (meters / metersPerPixel).toFloat()
}

private fun computeDesktopMarkerInitials(name: String): String {
    val parts = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return when {
        parts.isEmpty() -> "?"
        parts.size == 1 -> parts[0].take(2).uppercase(Locale.ROOT)
        else -> "${parts.first().first()}${parts.last().first()}".uppercase(Locale.ROOT)
    }
}

private fun buildSmoothTeardropPath(
    centerX: Float,
    centerY: Float,
    radius: Float,
    tipY: Float,
): Path {
    val distanceToTip = (tipY - centerY).coerceAtLeast(radius * 1.1f)
    val cosTheta = (radius / distanceToTip).coerceIn(0.1f, 0.95f)
    val thetaDeg = Math.toDegrees(acos(cosTheta.toDouble())).toFloat()
    val startAngleDeg = 90f + thetaDeg
    val sweepDeg = 360f - 2f * thetaDeg
    val rightAngleRad = Math.toRadians((90f - thetaDeg).toDouble())
    val rightTangentX = centerX + radius * cos(rightAngleRad).toFloat()
    val rightTangentY = centerY + radius * sin(rightAngleRad).toFloat()
    val leftTangentX = centerX - (rightTangentX - centerX)
    val leftTangentY = rightTangentY

    val oval = Rect(centerX - radius, centerY - radius, centerX + radius, centerY + radius)
    return Path().apply {
        arcTo(oval, startAngleDeg, sweepDeg, forceMoveTo = true)
        cubicTo(
            rightTangentX - (rightTangentX - centerX) * 0.25f,
            rightTangentY + (tipY - rightTangentY) * 0.25f,
            centerX + radius * 0.08f,
            tipY - radius * 0.08f,
            centerX,
            tipY,
        )
        cubicTo(
            centerX - radius * 0.08f,
            tipY - radius * 0.08f,
            leftTangentX + (centerX - leftTangentX) * 0.25f,
            leftTangentY + (tipY - leftTangentY) * 0.25f,
            leftTangentX,
            leftTangentY,
        )
        close()
    }
}

private fun DrawScope.drawDesktopUserMarker(
    tipX: Float,
    tipY: Float,
    headRadius: Float,
    pinHeight: Float,
    isLiveActive: Boolean,
    avatarBitmap: ImageBitmap?,
    markerTitle: String,
    textMeasurer: TextMeasurer,
) {
    val headCenterY = tipY - pinHeight + headRadius
    val pinPath = buildSmoothTeardropPath(tipX, headCenterY, headRadius, tipY)

    // Ground contact ellipse shadow directly under the pin tip
    val shadowW = headRadius * 0.68f
    val shadowH = headRadius * 0.24f
    drawOval(
        color = Color.Black.copy(alpha = 0.28f),
        topLeft = Offset(tipX - shadowW / 2f, tipY - shadowH / 2f),
        size = Size(shadowW, shadowH),
    )

    // Subtle drop shadow behind pin body
    translate(top = 1.5.dp.toPx()) {
        drawPath(path = pinPath, color = Color.Black.copy(alpha = 0.22f))
    }

    // Android MapMarkerBitmapHelper gradient body (emerald when live, royal blue otherwise)
    val topColor = if (isLiveActive) Color(0xFF10B981) else Color(0xFF3B82F6)
    val bottomColor = if (isLiveActive) Color(0xFF059669) else Color(0xFF1D4ED8)
    drawPath(
        path = pinPath,
        brush =
            Brush.verticalGradient(
                colors = listOf(topColor, bottomColor),
                startY = headCenterY - headRadius,
                endY = tipY,
            ),
    )

    // Crisp rim for contrast against bright/dark tiles
    drawPath(
        path = pinPath,
        color = Color.White.copy(alpha = 0.8f),
        style = Stroke(width = 1.2.dp.toPx()),
    )

    // Inner white frame around avatar
    val outerBorder = headRadius * 0.11f
    val whiteRadius = headRadius - outerBorder
    drawCircle(
        color = Color.White,
        radius = whiteRadius,
        center = Offset(tipX, headCenterY),
    )

    // Avatar photo or initials circle inside the teardrop head
    val avatarRadius = whiteRadius - headRadius * 0.11f
    val avatarCircle =
        Path().apply {
            addOval(Rect(tipX - avatarRadius, headCenterY - avatarRadius, tipX + avatarRadius, headCenterY + avatarRadius))
        }
    if (avatarBitmap != null) {
        val diameter = avatarRadius * 2f
        val scale = maxOf(diameter / avatarBitmap.width.toFloat(), diameter / avatarBitmap.height.toFloat())
        val drawW = (avatarBitmap.width * scale).roundToInt().coerceAtLeast(1)
        val drawH = (avatarBitmap.height * scale).roundToInt().coerceAtLeast(1)
        val dstX = (tipX - drawW / 2f).roundToInt()
        val dstY = (headCenterY - drawH / 2f).roundToInt()
        clipPath(avatarCircle) {
            drawImage(
                image = avatarBitmap,
                dstOffset = IntOffset(dstX, dstY),
                dstSize = IntSize(drawW, drawH),
            )
        }
    } else {
        val initBottom = if (isLiveActive) Color(0xFF047857) else Color(0xFF1E40AF)
        drawCircle(
            brush =
                Brush.verticalGradient(
                    colors = listOf(topColor, initBottom),
                    startY = headCenterY - avatarRadius,
                    endY = headCenterY + avatarRadius,
                ),
            radius = avatarRadius,
            center = Offset(tipX, headCenterY),
        )
        val initials = computeDesktopMarkerInitials(markerTitle)
        val fontSizePx = (avatarRadius * 0.86f).coerceAtLeast(8f)
        val textLayout =
            textMeasurer.measure(
                text = initials,
                style =
                    TextStyle(
                        color = Color.White,
                        fontSize = fontSizePx.toSp(),
                        fontWeight = FontWeight.Bold,
                    ),
            )
        drawText(
            textLayoutResult = textLayout,
            topLeft =
                Offset(
                    tipX - textLayout.size.width / 2f,
                    headCenterY - textLayout.size.height / 2f,
                ),
        )
    }

    // Subtle dark inner ring around avatar edge for polish
    drawCircle(
        color = Color.Black.copy(alpha = 0.14f),
        radius = avatarRadius,
        center = Offset(tipX, headCenterY),
        style = Stroke(width = 0.8.dp.toPx()),
    )
}

@Composable
internal fun DesktopLocationMapPreview(
    latitude: Double,
    longitude: Double,
    accuracyMeters: Float,
    isLiveActive: Boolean,
    markerTitle: String,
    markerAvatarUri: String,
    isDark: Boolean,
    modifier: Modifier = Modifier,
) {
    val loadedTiles = remember { mutableStateMapOf<String, ImageBitmap>() }
    var viewportSize by remember { mutableStateOf(IntSize(320, 136)) }
    val textMeasurer = rememberTextMeasurer()
    val avatarBitmap by
        produceState<ImageBitmap?>(initialValue = null, key1 = markerAvatarUri) {
            value =
                if (markerAvatarUri.isNotBlank()) {
                    withContext(Dispatchers.IO) { DesktopProfileImageStore.loadBitmap(markerAvatarUri) }
                } else {
                    null
                }
        }
    val (pinWorldX, pinWorldY) =
        remember(latitude, longitude) {
            latLngToWorldPixel(latitude, longitude, PREVIEW_ZOOM)
        }
    val maxTileIndex = (1 shl PREVIEW_ZOOM) - 1
    val visibleTileRange =
        remember(pinWorldX, pinWorldY, viewportSize) {
            val halfW = viewportSize.width / 2.0
            val halfH = viewportSize.height / 2.0
            val minTx = floor((pinWorldX - halfW) / TILE_SIZE_PX).toInt()
            val maxTx = ceil((pinWorldX + halfW) / TILE_SIZE_PX).toInt()
            val minTy = floor((pinWorldY - halfH) / TILE_SIZE_PX).toInt().coerceIn(0, maxTileIndex)
            val maxTy = ceil((pinWorldY + halfH) / TILE_SIZE_PX).toInt().coerceIn(0, maxTileIndex)
            minTx..maxTx to minTy..maxTy
        }

    LaunchedEffect(visibleTileRange) {
        val (xRange, yRange) = visibleTileRange
        val tilesCount = 1 shl PREVIEW_ZOOM
        for (ty in yRange) {
            for (rawTx in xRange) {
                val tx = ((rawTx % tilesCount) + tilesCount) % tilesCount
                val key = "$PREVIEW_ZOOM/$tx/$ty"
                if (loadedTiles.containsKey(key)) continue
                DesktopOsmTileCache.getMemoryCached(PREVIEW_ZOOM, tx, ty)?.let { cached ->
                    loadedTiles[key] = cached
                    continue
                }
                launch {
                    val bmp = DesktopOsmTileCache.loadTile(PREVIEW_ZOOM, tx, ty)
                    if (bmp != null) loadedTiles[key] = bmp
                }
            }
        }
    }

    val accentRingColor = if (isLiveActive) Color(0xFF10B981) else Color(0xFF3B82F6)
    Box(
        modifier =
            modifier
                .clipToBounds()
                .background(
                    Brush.linearGradient(
                        colors =
                            if (isDark) {
                                listOf(Color(0xFF1F3242), Color(0xFF192A38))
                            } else {
                                listOf(Color(0xFFDCEEF8), Color(0xFFE7F3E8))
                            },
                    ),
                ).onSizeChanged { viewportSize = it },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val halfW = size.width / 2.0
            val halfH = size.height / 2.0
            val minTx = floor((pinWorldX - halfW) / TILE_SIZE_PX).toInt()
            val maxTx = ceil((pinWorldX + halfW) / TILE_SIZE_PX).toInt()
            val minTy = floor((pinWorldY - halfH) / TILE_SIZE_PX).toInt().coerceIn(0, maxTileIndex)
            val maxTy = ceil((pinWorldY + halfH) / TILE_SIZE_PX).toInt().coerceIn(0, maxTileIndex)
            val tilesCount = 1 shl PREVIEW_ZOOM

            for (ty in minTy..maxTy) {
                for (rawTx in minTx..maxTx) {
                    val tx = ((rawTx % tilesCount) + tilesCount) % tilesCount
                    val bmp = loadedTiles["$PREVIEW_ZOOM/$tx/$ty"] ?: continue
                    val drawX = (rawTx * TILE_SIZE_PX - (pinWorldX - halfW)).roundToInt()
                    val drawY = (ty * TILE_SIZE_PX - (pinWorldY - halfH)).roundToInt()
                    drawImage(
                        image = bmp,
                        dstOffset = IntOffset(drawX, drawY),
                        dstSize = IntSize(TILE_SIZE_PX + 1, TILE_SIZE_PX + 1),
                    )
                }
            }

            val tipX = size.width / 2f
            val tipY = size.height / 2f + 12.dp.toPx()

            val accPx = metersToPixels(accuracyMeters, latitude, PREVIEW_ZOOM)
            if (accPx in 8f..(size.minDimension * 0.45f)) {
                drawCircle(
                    color = accentRingColor.copy(alpha = 0.14f),
                    radius = accPx,
                    center = Offset(tipX, tipY),
                )
                drawCircle(
                    color = accentRingColor.copy(alpha = 0.45f),
                    radius = accPx,
                    center = Offset(tipX, tipY),
                    style = Stroke(width = 1.dp.toPx()),
                )
            }

            drawDesktopUserMarker(
                tipX = tipX,
                tipY = tipY,
                headRadius = 14.dp.toPx(),
                pinHeight = 36.dp.toPx(),
                isLiveActive = isLiveActive,
                avatarBitmap = avatarBitmap,
                markerTitle = markerTitle,
                textMeasurer = textMeasurer,
            )
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DesktopLiveLocationMapDialog(
    container: DesktopAppContainer,
    peer: P2pPeerConfig,
    chatId: String,
    payload: ChatRichPayload,
    liveSession: DesktopLiveLocationSession?,
    isOutgoing: Boolean,
    markerTitle: String = "",
    markerAvatarUri: String = "",
    onCopyCoordinates: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val textMeasurer = rememberTextMeasurer()
    var zoom by remember { mutableIntStateOf(DEFAULT_ZOOM) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    var viewportSize by remember { mutableStateOf(IntSize(860, 520)) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var isRefreshingNow by remember { mutableStateOf(false) }
    var refreshNotice by remember { mutableStateOf<String?>(null) }
    val loadedTiles = remember { mutableStateMapOf<String, ImageBitmap>() }
    val avatarBitmap by
        produceState<ImageBitmap?>(initialValue = null, key1 = markerAvatarUri) {
            value =
                if (markerAvatarUri.isNotBlank()) {
                    withContext(Dispatchers.IO) { DesktopProfileImageStore.loadBitmap(markerAvatarUri) }
                } else {
                    null
                }
        }

    val effectiveLat = liveSession?.latitude?.takeIf { it != 0.0 } ?: payload.latitude
    val effectiveLng = liveSession?.longitude?.takeIf { it != 0.0 } ?: payload.longitude
    val effectiveAccuracy = liveSession?.accuracyMeters ?: payload.accuracyMeters
    val effectiveSpeedMps = liveSession?.speedMps ?: payload.speedMps
    val effectiveUpdatedAt = liveSession?.updatedAtMs?.takeIf { it > 0L } ?: payload.locationUpdatedAtMs
    val effectiveMode = liveSession?.mode?.ifBlank { payload.liveMode } ?: payload.liveMode
    val effectiveExpiresAt = liveSession?.expiresAtMs?.takeIf { it > 0L } ?: payload.liveExpiresAtMs
    val isApproximate = payload.isApproximate || liveSession?.isApproximate == true
    val isLiveMessage = payload.liveSessionId.isNotBlank() || liveSession != null
    val isLiveActive =
        liveSession?.isEffectivelyActive(nowMs)
            ?: (
                payload.isLiveActive &&
                    (effectiveMode != LiveLocationMode.TIMED || effectiveExpiresAt == 0L || nowMs < effectiveExpiresAt)
            )
    val coordsText = ChatRichContentFormatter.formatCoordinates(effectiveLat, effectiveLng)
    val isPannedAway = abs(panX) > 4f || abs(panY) > 4f
    val hasValidCoords = effectiveLat != 0.0 || effectiveLng != 0.0
    val displayTitle =
        payload.label.ifBlank {
            markerTitle.ifBlank {
                if (isLiveMessage) "Live Location" else "Shared Location"
            }
        }
    val effectiveMarkerTitle = markerTitle.ifBlank { displayTitle }

    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1000L.milliseconds)
        }
    }

    LaunchedEffect(effectiveUpdatedAt) {
        isRefreshingNow = false
    }

    LaunchedEffect(isRefreshingNow) {
        if (isRefreshingNow) {
            delay(AGE_TICK_INTERVAL_MS.milliseconds)
            isRefreshingNow = false
        }
    }

    DisposableEffect(peer.peerId, payload.liveSessionId, isOutgoing, isLiveMessage) {
        if (isLiveMessage && !isOutgoing && payload.liveSessionId.isNotBlank()) {
            container.locationManager.startWatchingSession(peer, chatId, payload.liveSessionId)
        }
        onDispose {
            if (isLiveMessage && !isOutgoing && payload.liveSessionId.isNotBlank()) {
                container.locationManager.stopWatchingSession(peer, chatId, payload.liveSessionId)
            }
        }
    }

    val (pinWorldX, pinWorldY) =
        remember(effectiveLat, effectiveLng, zoom) {
            latLngToWorldPixel(effectiveLat, effectiveLng, zoom)
        }
    val centerWorldX = pinWorldX - panX
    val centerWorldY = pinWorldY - panY
    val maxTileIndex = (1 shl zoom) - 1

    val visibleTileRange =
        remember(centerWorldX, centerWorldY, viewportSize, zoom) {
            val halfW = viewportSize.width / 2.0
            val halfH = viewportSize.height / 2.0
            val minTx = floor((centerWorldX - halfW) / TILE_SIZE_PX).toInt()
            val maxTx = ceil((centerWorldX + halfW) / TILE_SIZE_PX).toInt()
            val minTy = floor((centerWorldY - halfH) / TILE_SIZE_PX).toInt().coerceIn(0, maxTileIndex)
            val maxTy = ceil((centerWorldY + halfH) / TILE_SIZE_PX).toInt().coerceIn(0, maxTileIndex)
            Triple(minTx..maxTx, minTy..maxTy, zoom)
        }

    LaunchedEffect(visibleTileRange, hasValidCoords) {
        if (!hasValidCoords) return@LaunchedEffect
        val (xRange, yRange, z) = visibleTileRange
        val tilesCount = 1 shl z
        for (ty in yRange) {
            for (rawTx in xRange) {
                val tx = ((rawTx % tilesCount) + tilesCount) % tilesCount
                val key = "$z/$tx/$ty"
                if (loadedTiles.containsKey(key)) continue
                DesktopOsmTileCache.getMemoryCached(z, tx, ty)?.let { cached ->
                    loadedTiles[key] = cached
                    continue
                }
                launch {
                    val bmp = DesktopOsmTileCache.loadTile(z, tx, ty)
                    if (bmp != null) loadedTiles[key] = bmp
                }
            }
        }
    }

    val pulse = rememberInfiniteTransition(label = "LiveMapPulse")
    val pulseProgressState =
        pulse.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1400), RepeatMode.Restart),
            label = "LiveMapPulseProgress",
        )

    val markerAccent = if (isLiveActive) Color(0xFF10B981) else Color(0xFF3B82F6)
    val badgeText =
        if (isLiveMessage) {
            formatDesktopLiveBadgeText(
                mode = effectiveMode,
                isLiveActive = isLiveActive,
                expiresAtMs = effectiveExpiresAt,
                nowMs = nowMs,
            )
        } else {
            payload.address.ifBlank { coordsText }
        }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
            tonalElevation = 4.dp,
            shadowElevation = 16.dp,
            modifier =
                Modifier
                    .fillMaxWidth(0.92f)
                    .widthIn(max = 880.dp)
                    .heightIn(max = 720.dp)
                    .padding(16.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header matching mobile FullScreenLiveMapViewer TopAppBar with clear top-right Close button
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            displayTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isLiveActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Close")
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Large Interactive Slippy Map Viewport
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .height(480.dp)
                            .background(Color(0xFFE6EDF2))
                            .clipToBounds()
                            .graphicsLayer(clip = true)
                            .onSizeChanged { viewportSize = it }
                            .pointerInput(Unit) {
                                detectDragGestures { change, dragAmount ->
                                    change.consume()
                                    panX += dragAmount.x
                                    panY += dragAmount.y
                                }
                            }.onPointerEvent(PointerEventType.Scroll) { event ->
                                val deltaY =
                                    event.changes
                                        .firstOrNull()
                                        ?.scrollDelta
                                        ?.y ?: 0f
                                if (deltaY < -0.1f && zoom < MAX_ZOOM) {
                                    zoom += 1
                                    panX *= 2f
                                    panY *= 2f
                                } else if (deltaY > 0.1f && zoom > MIN_ZOOM) {
                                    zoom -= 1
                                    panX /= 2f
                                    panY /= 2f
                                }
                            },
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val halfW = size.width / 2.0
                        val halfH = size.height / 2.0
                        val minTx = floor((centerWorldX - halfW) / TILE_SIZE_PX).toInt()
                        val maxTx = ceil((centerWorldX + halfW) / TILE_SIZE_PX).toInt()
                        val minTy = floor((centerWorldY - halfH) / TILE_SIZE_PX).toInt().coerceIn(0, maxTileIndex)
                        val maxTy = ceil((centerWorldY + halfH) / TILE_SIZE_PX).toInt().coerceIn(0, maxTileIndex)
                        val tilesCount = 1 shl zoom

                        for (ty in minTy..maxTy) {
                            for (rawTx in minTx..maxTx) {
                                val tx = ((rawTx % tilesCount) + tilesCount) % tilesCount
                                val bmp = loadedTiles["$zoom/$tx/$ty"] ?: continue
                                val drawX = (rawTx * TILE_SIZE_PX - (centerWorldX - halfW)).roundToInt()
                                val drawY = (ty * TILE_SIZE_PX - (centerWorldY - halfH)).roundToInt()
                                drawImage(
                                    image = bmp,
                                    dstOffset = IntOffset(drawX, drawY),
                                    dstSize = IntSize(TILE_SIZE_PX + 1, TILE_SIZE_PX + 1),
                                )
                            }
                        }

                        // Exact screen position of the peer's pin
                        val pinScreenX = (size.width / 2f) + panX
                        val pinScreenY = (size.height / 2f) + panY

                        // Web Mercator accuracy ring
                        val accPx = metersToPixels(effectiveAccuracy, effectiveLat, zoom)
                        if (accPx in 8f..(maxOf(size.width, size.height) * 0.45f)) {
                            drawCircle(
                                color = markerAccent.copy(alpha = 0.12f),
                                radius = accPx,
                                center = Offset(pinScreenX, pinScreenY),
                            )
                            drawCircle(
                                color = markerAccent.copy(alpha = 0.45f),
                                radius = accPx,
                                center = Offset(pinScreenX, pinScreenY),
                                style = Stroke(width = 1.2.dp.toPx()),
                            )
                        }

                        // Pulsing live halo when active
                        if (isLiveActive) {
                            val pulseProgress = pulseProgressState.value
                            val haloRadius = 18.dp.toPx() + (38.dp.toPx() * pulseProgress)
                            drawCircle(
                                color = markerAccent.copy(alpha = (1f - pulseProgress) * 0.34f),
                                radius = haloRadius,
                                center = Offset(pinScreenX, pinScreenY),
                            )
                        }

                        // Android-style peer avatar/initials teardrop marker
                        drawDesktopUserMarker(
                            tipX = pinScreenX,
                            tipY = pinScreenY,
                            headRadius = 21.dp.toPx(),
                            pinHeight = 54.dp.toPx(),
                            isLiveActive = isLiveActive,
                            avatarBitmap = avatarBitmap,
                            markerTitle = effectiveMarkerTitle,
                            textMeasurer = textMeasurer,
                        )
                    }

                    // Top-left zoom badge
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                        shadowElevation = 2.dp,
                        modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
                    ) {
                        Text(
                            text = "Zoom $zoom",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }

                    // Bottom-left OpenStreetMap attribution
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
                        modifier = Modifier.align(Alignment.BottomStart).padding(12.dp),
                    ) {
                        Text(
                            text = "© OpenStreetMap contributors • Drag to pan, scroll to zoom",
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }

                    // Bottom-right floating control stack
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                        shadowElevation = 4.dp,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(14.dp),
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            IconButton(
                                enabled = zoom < MAX_ZOOM,
                                onClick = {
                                    zoom += 1
                                    panX *= 2f
                                    panY *= 2f
                                },
                                modifier = Modifier.size(38.dp),
                            ) {
                                Icon(Icons.Default.Add, contentDescription = "Zoom in", modifier = Modifier.size(18.dp))
                            }
                            HorizontalDivider(modifier = Modifier.width(26.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                            IconButton(
                                enabled = zoom > MIN_ZOOM,
                                onClick = {
                                    zoom -= 1
                                    panX /= 2f
                                    panY /= 2f
                                },
                                modifier = Modifier.size(38.dp),
                            ) {
                                Icon(Icons.Default.Remove, contentDescription = "Zoom out", modifier = Modifier.size(18.dp))
                            }
                            HorizontalDivider(modifier = Modifier.width(26.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                            IconButton(
                                onClick = {
                                    panX = 0f
                                    panY = 0f
                                },
                                modifier = Modifier.size(38.dp),
                            ) {
                                Icon(
                                    Icons.Default.MyLocation,
                                    contentDescription = "Center on location",
                                    tint = if (isPannedAway) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }

                // Bottom metadata & actions bar matching mobile FullScreenLiveMapViewer
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 3.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val precisionLabel =
                            when {
                                isApproximate -> "Approximate (~1 km)"
                                effectiveAccuracy > 0f -> "Accuracy ±${effectiveAccuracy.toInt()} m"
                                else -> "Exact"
                            }
                        val ageLabel = formatRelativeAge(effectiveUpdatedAt, nowMs)
                        val metaSummary =
                            buildString {
                                append(String.format(Locale.US, "%.5f, %.5f", effectiveLat, effectiveLng))
                                append(" • ")
                                append(precisionLabel)
                                if (effectiveSpeedMps >= 0f) {
                                    append(" • ${(effectiveSpeedMps * 3.6f).toInt()} km/h")
                                }
                                if (ageLabel.isNotBlank()) {
                                    append(" • Updated $ageLabel")
                                }
                            }
                        Text(
                            text = metaSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (payload.address.isNotBlank() && payload.address != displayTitle) {
                            Text(
                                text = payload.address,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        refreshNotice?.let {
                            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedButton(
                                shape = MaterialTheme.shapes.large,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
                                onClick = {
                                    DesktopMediaHelper.openLocationInMaps(
                                        payload.copy(latitude = effectiveLat, longitude = effectiveLng),
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Open in Maps")
                            }
                            OutlinedButton(
                                shape = MaterialTheme.shapes.large,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
                                onClick = { onCopyCoordinates(coordsText) },
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Copy")
                            }
                            if (!isOutgoing && isLiveActive) {
                                Button(
                                    shape = MaterialTheme.shapes.large,
                                    enabled = !isRefreshingNow,
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
                                    onClick = {
                                        isRefreshingNow = true
                                        refreshNotice = null
                                        scope.launch {
                                            val res = container.locationManager.requestPeerLocation(peer, chatId, payload.liveSessionId)
                                            if (res.isFailure) {
                                                isRefreshingNow = false
                                                refreshNotice = res.exceptionOrNull()?.message ?: "Request failed"
                                            } else {
                                                refreshNotice = "Requested fresh location from peer"
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    if (isRefreshingNow) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.padding(end = 6.dp).size(16.dp),
                                            strokeWidth = 2.dp,
                                        )
                                        Text("Refreshing…")
                                    } else {
                                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Refresh now")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatRelativeAge(
    timestampMs: Long,
    nowMs: Long,
): String {
    if (timestampMs <= 0L) return ""
    val diffSec = ((nowMs - timestampMs) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 10L -> "just now"
        diffSec < 60L -> "${diffSec}s ago"
        diffSec < 3600L -> "${diffSec / 60L}m ago"
        else -> "${diffSec / 3600L}h ago"
    }
}
