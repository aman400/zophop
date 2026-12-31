package dev.zophop.desktop

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.KeyboardDoubleArrowDown
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zophop.core.ui.formatWithCachedPattern
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pPeerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import java.util.Calendar
import kotlin.time.Duration.Companion.milliseconds

@Composable
internal fun DeliveryStatusIcon(
    status: String,
    palette: DesktopChatPalette? = null,
) {
    val icon =
        when (status) {
            ChatDeliveryStatus.DELIVERED, ChatDeliveryStatus.READ -> Icons.Default.DoneAll
            ChatDeliveryStatus.SENT -> Icons.Default.Check
            else -> Icons.Default.Schedule
        }
    val tint =
        if (status == ChatDeliveryStatus.READ) {
            palette?.accent ?: MaterialTheme.colorScheme.primary
        } else {
            palette?.outgoingMeta ?: MaterialTheme.colorScheme.onSurfaceVariant
        }
    Icon(icon, contentDescription = status, tint = tint, modifier = Modifier.size(14.dp))
}

@Composable
fun PeerAvatar(
    name: String,
    sizeDp: Int,
    avatarUri: String = "",
    imageVersion: Int? = null,
) {
    val resolvedVersion =
        imageVersion ?: DesktopProfileImageStore.imageVersion.collectAsState().value
    val avatarBitmap by
        produceState<ImageBitmap?>(initialValue = null, key1 = avatarUri, key2 = resolvedVersion) {
            value =
                if (avatarUri.isNotBlank()) {
                    withContext(Dispatchers.IO) { DesktopProfileImageStore.loadBitmap(avatarUri) }
                } else {
                    null
                }
        }
    val initials =
        remember(name) {
            name
                .trim()
                .split(WHITESPACE_REGEX)
                .filter { it.isNotBlank() }
                .take(2)
                .joinToString("") { it.first().uppercase() }
                .ifBlank { "?" }
        }
    Box(
        modifier =
            Modifier
                .size(sizeDp.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        if (avatarBitmap != null) {
            Image(
                bitmap = avatarBitmap!!,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                initials,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

fun parsePeers(credentials: List<Credential>): List<P2pPeerConfig> =
    credentials
        .filter { it.type == CredentialType.P2P_PEER }
        .map { P2pIdentityStore.credentialToPeer(it) }

internal val cachedCalendar =
    object : ThreadLocal<Calendar>() {
        override fun initialValue(): Calendar = Calendar.getInstance()
    }

internal fun threadLocalCalendar(epochMillis: Long): Calendar {
    val cal = cachedCalendar.get() ?: Calendar.getInstance().also { cachedCalendar.set(it) }
    cal.timeInMillis = epochMillis
    return cal
}

internal fun isSameDesktopCalendarDay(
    firstMs: Long,
    secondMs: Long,
): Boolean {
    val c1 = threadLocalCalendar(firstMs)
    val y1 = c1.get(Calendar.YEAR)
    val d1 = c1.get(Calendar.DAY_OF_YEAR)
    val c2 = threadLocalCalendar(secondMs)
    return y1 == c2.get(Calendar.YEAR) && d1 == c2.get(Calendar.DAY_OF_YEAR)
}

internal fun formatDetailDateSeparator(
    epochMillis: Long,
    nowMillis: Long = System.currentTimeMillis(),
): String {
    if (epochMillis <= 0L) return ""
    val cal = threadLocalCalendar(nowMillis)
    val nowYear = cal.get(Calendar.YEAR)
    val nowDay = cal.get(Calendar.DAY_OF_YEAR)
    cal.add(Calendar.DAY_OF_YEAR, -1)
    val yesterdayYear = cal.get(Calendar.YEAR)
    val yesterdayDay = cal.get(Calendar.DAY_OF_YEAR)
    cal.timeInMillis = nowMillis
    cal.add(Calendar.DAY_OF_YEAR, -6)
    cal.set(Calendar.HOUR_OF_DAY, 0)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    val weekStartMs = cal.timeInMillis

    val target = threadLocalCalendar(epochMillis)
    val targetYear = target.get(Calendar.YEAR)
    val targetDay = target.get(Calendar.DAY_OF_YEAR)
    return when {
        nowYear == targetYear && nowDay == targetDay -> "Today"
        yesterdayYear == targetYear && yesterdayDay == targetDay -> "Yesterday"
        epochMillis in weekStartMs..nowMillis ->
            formatWithCachedPattern(epochMillis, "EEEE")
        nowYear == targetYear ->
            formatWithCachedPattern(epochMillis, "MMM d")
        else -> formatWithCachedPattern(epochMillis, "MMM d, yyyy")
    }
}

@Composable
internal fun DesktopScrollStickyDateOverlay(
    chatId: String,
    listState: LazyListState,
    reversedTimelineItems: List<DesktopTimelineItem>,
    palette: DesktopChatPalette,
    hasTypingBubble: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var stickyDateVisible by remember(chatId) { mutableStateOf(false) }
    val currentItems by rememberUpdatedState(reversedTimelineItems)
    val currentHasTypingBubble by rememberUpdatedState(hasTypingBubble)
    val stickyDateTimestamp by
        remember(listState) {
            derivedStateOf {
                val visibleItems = listState.layoutInfo.visibleItemsInfo
                val topItemIndex =
                    visibleItems
                        .filter {
                            val key = it.key.toString()
                            key != "e2e_notice" &&
                                key != "peer_typing_bubble" &&
                                key != "history_controls" &&
                                !key.startsWith("unread_divider_")
                        }
                        .maxOfOrNull { it.index }
                        ?: listState.firstVisibleItemIndex
                val itemIndex = (topItemIndex - if (currentHasTypingBubble) 1 else 0).coerceAtLeast(0)
                currentItems.getOrNull(itemIndex)?.leadMessage?.timestamp
            }
        }

    LaunchedEffect(listState, chatId) {
        var armed = false
        snapshotFlow {
            listState.isScrollInProgress to listState.firstVisibleItemIndex
        }.distinctUntilChanged()
            .collectLatest { (scrolling, _) ->
                if (!armed) {
                    delay(STICKY_DATE_ARM_DELAY_MS.milliseconds)
                    armed = true
                    return@collectLatest
                }
                if (scrolling) {
                    stickyDateVisible = true
                } else if (stickyDateVisible) {
                    delay(STICKY_DATE_AUTO_DISMISS_MS.milliseconds)
                    stickyDateVisible = false
                }
            }
    }

    val isToday =
        remember(stickyDateTimestamp) {
            stickyDateTimestamp?.let { isSameDesktopCalendarDay(it, System.currentTimeMillis()) } == true
        }

    DesktopStickyDateHeader(
        visible = stickyDateVisible && stickyDateTimestamp != null && !isToday,
        timestamp = stickyDateTimestamp ?: 0L,
        palette = palette,
        modifier = modifier,
    )
}

@Composable
internal fun DesktopHistoryControlsRow(
    hasMoreHistory: Boolean,
    canShowLess: Boolean,
    remainingOlderCount: Int,
    isLoadingFromPhone: Boolean = false,
    onShowMore: () -> Unit,
    onShowLess: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (hasMoreHistory) {
            OutlinedButton(
                onClick = onShowMore,
                enabled = !isLoadingFromPhone,
                shape = RoundedCornerShape(18.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(
                    when {
                        isLoadingFromPhone -> "Loading older messages…"
                        remainingOlderCount > 0 -> "Show more ($remainingOlderCount older)"
                        else -> "Load older messages from phone"
                    },
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        if (canShowLess) {
            TextButton(
                onClick = onShowLess,
                shape = RoundedCornerShape(18.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    "Show less",
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

@Composable
internal fun DesktopDateSeparator(
    timestamp: Long,
    palette: DesktopChatPalette,
) {
    val label = remember(timestamp) { formatDetailDateSeparator(timestamp) }
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        DesktopDatePill(label = label, palette = palette)
    }
}

@Composable
internal fun DesktopStickyDateHeader(
    visible: Boolean,
    timestamp: Long,
    palette: DesktopChatPalette,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(150)) + slideInVertically(tween(150)) { -it / 2 },
        exit = fadeOut(tween(240)) + slideOutVertically(tween(240)) { -it / 2 },
        modifier = modifier,
    ) {
        val label = remember(timestamp) { formatDetailDateSeparator(timestamp) }
        AnimatedContent(
            targetState = label,
            transitionSpec = { fadeIn(tween(120)) togetherWith fadeOut(tween(100)) },
            label = "DesktopStickyDateLabel",
        ) { currentLabel ->
            if (currentLabel.isNotBlank()) {
                DesktopDatePill(
                    label = currentLabel,
                    palette = palette,
                    isFloating = true,
                )
            }
        }
    }
}

@Composable
internal fun DesktopDatePill(
    label: String,
    palette: DesktopChatPalette,
    modifier: Modifier = Modifier,
    isFloating: Boolean = false,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = palette.dateSeparatorBg.copy(alpha = if (isFloating) 0.96f else 0.92f),
        border = BorderStroke(0.5.dp, palette.incomingBorder),
        tonalElevation = if (isFloating) 2.dp else 0.dp,
        shadowElevation = if (isFloating) 3.dp else 0.5.dp,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = palette.incomingMeta,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        )
    }
}

@Composable
internal fun DesktopScrollToBottomButton(
    visible: Boolean,
    unreadCount: Int,
    palette: DesktopChatPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter =
            fadeIn(tween(150)) +
                scaleIn(initialScale = 0.78f, animationSpec = spring(dampingRatio = 0.72f)) +
                slideInVertically(tween(150)) { it / 2 },
        exit =
            fadeOut(tween(120)) +
                scaleOut(targetScale = 0.8f, animationSpec = tween(120)) +
                slideOutVertically(tween(120)) { it / 2 },
        modifier = modifier,
    ) {
        Box {
            Surface(
                onClick = onClick,
                shape = CircleShape,
                color = palette.composerFieldBg,
                border = BorderStroke(0.6.dp, palette.incomingBorder),
                tonalElevation = 3.dp,
                shadowElevation = 4.dp,
                modifier =
                    Modifier
                        .size(42.dp)
                        .semantics {
                            contentDescription = "Scroll to latest message"
                        },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.KeyboardDoubleArrowDown,
                        contentDescription = null,
                        tint = palette.incomingMeta,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            if (unreadCount > 0) {
                val badgeText = if (unreadCount > 99) "99+" else "$unreadCount"
                Surface(
                    shape = CircleShape,
                    color = palette.accent,
                    modifier =
                        Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 4.dp, y = (-4).dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = palette.onAccent,
                            fontSize = 10.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun DesktopTypingIndicatorBubble(
    palette: DesktopChatPalette,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.CenterStart,
    ) {
        Surface(
            shape = resolveDesktopBubbleShape(isOutgoing = false, isFirstInGroup = true),
            color = palette.incomingBubbleBg,
            border = BorderStroke(0.5.dp, palette.incomingBorder),
            tonalElevation = 1.dp,
            shadowElevation = 1.dp,
        ) {
            DesktopTypingDotsIndicator(
                dotColor = palette.accent,
                dotSize = 7.dp,
                modifier =
                    Modifier.padding(
                        start = 10.dp + BUBBLE_TAIL_WIDTH,
                        end = 12.dp,
                        top = 11.dp,
                        bottom = 11.dp,
                    ),
            )
        }
    }
}

@Composable
internal fun DesktopTypingDotsIndicator(
    dotColor: Color,
    dotSize: Dp,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current.density
    val transition = rememberInfiniteTransition(label = "DesktopTypingDotsTransition")
    val dot1OffsetState =
        transition.animateFloat(
            initialValue = 0f,
            targetValue = -3f,
            animationSpec =
                infiniteRepeatable(
                    animation = tween(TYPING_DOT_ANIM_MS, easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse,
                ),
            label = "DesktopDot1Offset",
        )
    val dot2OffsetState =
        transition.animateFloat(
            initialValue = 0f,
            targetValue = -3f,
            animationSpec =
                infiniteRepeatable(
                    animation = tween(TYPING_DOT_ANIM_MS, delayMillis = TYPING_DOT2_DELAY_MS, easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse,
                ),
            label = "DesktopDot2Offset",
        )
    val dot3OffsetState =
        transition.animateFloat(
            initialValue = 0f,
            targetValue = -3f,
            animationSpec =
                infiniteRepeatable(
                    animation = tween(TYPING_DOT_ANIM_MS, delayMillis = TYPING_DOT3_DELAY_MS, easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse,
                ),
            label = "DesktopDot3Offset",
        )
    val dotOffsetStates = remember(dot1OffsetState, dot2OffsetState, dot3OffsetState) { listOf(dot1OffsetState, dot2OffsetState, dot3OffsetState) }

    Row(
        horizontalArrangement = Arrangement.spacedBy(2.5.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier,
    ) {
        dotOffsetStates.forEach { offsetState ->
            Box(
                modifier =
                    Modifier
                        .graphicsLayer { translationY = offsetState.value * density }
                        .size(dotSize)
                        .background(dotColor, CircleShape),
            )
        }
    }
}
