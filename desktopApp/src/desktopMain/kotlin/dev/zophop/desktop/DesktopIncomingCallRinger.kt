package dev.zophop.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private val RingerBackdrop = Color(0xFF0B141A).copy(alpha = 0.86f)
private val RingerCardTop = Color(0xFF1F2C34)
private val RingerCardBottom = Color(0xFF111B21)
private val RingerCardBorder = Color(0xFF2A3942)
private val RingerAccentGreen = Color(0xFF00A884)
private val RingerDeclineRed = Color(0xFFEA0038)
private val RingerMutedButton = Color(0xFF2A3942)
private val RingerSecondaryText = Color(0xFF8696A0)

@Composable
internal fun DesktopIncomingCallRingerOverlay(
    visible: Boolean,
    callId: String,
    callerName: String,
    avatarUri: String,
    isVideoCall: Boolean,
    isMirrorOnly: Boolean,
    onAccept: (() -> Unit)?,
    onDecline: () -> Unit,
    onSilenceRingtone: () -> Unit,
) {
    var ringtoneSilenced by remember(callId) { mutableStateOf(false) }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.94f, animationSpec = tween(220)),
        exit = fadeOut(tween(150)) + scaleOut(targetScale = 0.96f, animationSpec = tween(150)),
    ) {
        val blockerInteraction = remember { MutableInteractionSource() }
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(RingerBackdrop)
                    .clickable(interactionSource = blockerInteraction, indication = null, onClick = {}),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                shadowElevation = 24.dp,
                color = Color.Transparent,
                modifier =
                    Modifier
                        .width(380.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(Brush.verticalGradient(listOf(RingerCardTop, RingerCardBottom)))
                        .border(1.dp, RingerCardBorder, RoundedCornerShape(24.dp)),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    // End-to-end encrypted pill
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = Color(0xFF0B141A).copy(alpha = 0.55f),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = RingerAccentGreen,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = "End-to-end encrypted",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.9f),
                            )
                        }
                    }

                    // Pulsing caller avatar with call-type badge
                    PulsingCallerAvatar(
                        callerName = callerName,
                        avatarUri = avatarUri,
                        isVideoCall = isVideoCall,
                    )

                    // Caller name & call kind
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = callerName,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = if (isVideoCall) Icons.Default.Videocam else Icons.Default.Call,
                                contentDescription = null,
                                tint = RingerAccentGreen,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text =
                                    when {
                                        isMirrorOnly && isVideoCall -> "Incoming video call on phone"
                                        isMirrorOnly -> "Incoming voice call on phone"
                                        isVideoCall -> "Incoming video call"
                                        else -> "Incoming voice call"
                                    },
                                style = MaterialTheme.typography.bodyMedium,
                                color = RingerSecondaryText,
                            )
                        }
                    }

                    // Action buttons
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.Top,
                    ) {
                        RingerCircleAction(
                            icon = Icons.Default.CallEnd,
                            label = "Decline",
                            containerColor = RingerDeclineRed,
                            contentColor = Color.White,
                            buttonSizeDp = 58,
                            onClick = onDecline,
                        )

                        RingerCircleAction(
                            icon = if (ringtoneSilenced) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                            label = if (ringtoneSilenced) "Silenced" else "Silence",
                            containerColor = if (ringtoneSilenced) Color.White else RingerMutedButton,
                            contentColor = if (ringtoneSilenced) Color(0xFF0B141A) else Color.White,
                            buttonSizeDp = 50,
                            onClick = {
                                ringtoneSilenced = true
                                onSilenceRingtone()
                            },
                        )

                        if (onAccept != null) {
                            RingerCircleAction(
                                icon = if (isVideoCall) Icons.Default.Videocam else Icons.Default.Call,
                                label = "Accept",
                                containerColor = RingerAccentGreen,
                                contentColor = Color.White,
                                buttonSizeDp = 58,
                                onClick = onAccept,
                            )
                        }
                    }

                    if (isMirrorOnly) {
                        Text(
                            text = "Answer on your phone, or wait a moment for desktop audio/video",
                            style = MaterialTheme.typography.labelSmall,
                            color = RingerSecondaryText.copy(alpha = 0.85f),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PulsingCallerAvatar(
    callerName: String,
    avatarUri: String,
    isVideoCall: Boolean,
) {
    val pulse = rememberInfiniteTransition(label = "IncomingCallPulse")
    val ring1Progress by pulse.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec =
            infiniteRepeatable(
                animation = tween(durationMillis = 1800, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart,
            ),
        label = "Ring1",
    )
    val ring2Progress by pulse.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec =
            infiniteRepeatable(
                animation = tween(durationMillis = 1800, delayMillis = 650, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart,
            ),
        label = "Ring2",
    )

    Box(
        modifier = Modifier.size(168.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier =
                Modifier
                    .size(112.dp)
                    .graphicsLayer {
                        val scale = 1f + 0.48f * ring1Progress
                        scaleX = scale
                        scaleY = scale
                        alpha = (1f - ring1Progress) * 0.42f
                    }.clip(CircleShape)
                    .background(RingerAccentGreen),
        )
        Box(
            modifier =
                Modifier
                    .size(112.dp)
                    .graphicsLayer {
                        val scale = 1f + 0.48f * ring2Progress
                        scaleX = scale
                        scaleY = scale
                        alpha = (1f - ring2Progress) * 0.34f
                    }.clip(CircleShape)
                    .background(RingerAccentGreen),
        )
        Box(modifier = Modifier.size(112.dp)) {
            PeerAvatar(
                name = callerName,
                sizeDp = 112,
                avatarUri = avatarUri,
            )
            Surface(
                shape = CircleShape,
                color = RingerAccentGreen,
                shadowElevation = 4.dp,
                modifier =
                    Modifier
                        .size(32.dp)
                        .align(Alignment.BottomEnd)
                        .border(2.dp, RingerCardBottom, CircleShape),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isVideoCall) Icons.Default.Videocam else Icons.Default.Call,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun RingerCircleAction(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    contentColor: Color,
    buttonSizeDp: Int,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.width(80.dp),
    ) {
        Box(
            modifier = Modifier.size(58.dp),
            contentAlignment = Alignment.Center,
        ) {
            IconButton(
                onClick = onClick,
                modifier =
                    Modifier
                        .size(buttonSizeDp.dp)
                        .clip(CircleShape)
                        .background(containerColor),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = contentColor,
                    modifier = Modifier.size(if (buttonSizeDp >= 58) 26.dp else 22.dp),
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.9f),
            maxLines = 1,
        )
    }
}
