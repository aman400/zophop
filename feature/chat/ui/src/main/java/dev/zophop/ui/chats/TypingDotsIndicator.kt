package dev.zophop.ui.chats

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
fun TypingDotsIndicator(
    modifier: Modifier = Modifier,
    dotColor: Color = Color(0xFF25D366),
    dotSize: Dp = 4.dp,
) {
    val density = LocalDensity.current.density
    val transition = rememberInfiniteTransition(label = "TypingDotsTransition")
    val dot1Offset by transition.animateFloat(
        initialValue = 0f,
        targetValue = -3f,
        animationSpec = infiniteRepeatable(
            animation = tween(320, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "Dot1Offset",
    )
    val dot2Offset by transition.animateFloat(
        initialValue = 0f,
        targetValue = -3f,
        animationSpec = infiniteRepeatable(
            animation = tween(320, delayMillis = 110, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "Dot2Offset",
    )
    val dot3Offset by transition.animateFloat(
        initialValue = 0f,
        targetValue = -3f,
        animationSpec = infiniteRepeatable(
            animation = tween(320, delayMillis = 220, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "Dot3Offset",
    )

    Row(
        horizontalArrangement = Arrangement.spacedBy(2.5.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.padding(start = 3.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .graphicsLayer { translationY = dot1Offset * density }
                    .size(dotSize)
                    .background(dotColor, CircleShape),
        )
        Box(
            modifier =
                Modifier
                    .graphicsLayer { translationY = dot2Offset * density }
                    .size(dotSize)
                    .background(dotColor, CircleShape),
        )
        Box(
            modifier =
                Modifier
                    .graphicsLayer { translationY = dot3Offset * density }
                    .size(dotSize)
                    .background(dotColor, CircleShape),
        )
    }
}
