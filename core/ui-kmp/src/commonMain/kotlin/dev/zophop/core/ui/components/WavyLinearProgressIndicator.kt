package dev.zophop.core.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

/**
 * Android 16 / Material 3 Expressive-style horizontal wavy progress indicator.
 *
 * - Determinate mode ([progress] != null): renders an animated traveling wave across
 *   the active portion, a subtle gap, a flat rounded remaining track, and an end stop dot.
 * - Indeterminate mode ([progress] == null): renders a flowing wavy bar across the track.
 * - Automatically flattens the wave and pauses animation when [animate] is `false`
 *   (e.g., paused transfer or fast list scrolling).
 */
@Composable
fun WavyLinearProgressIndicator(
    modifier: Modifier = Modifier,
    progress: (() -> Float)? = null,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = color.copy(alpha = 0.22f),
    strokeWidth: Dp = 3.dp,
    amplitude: Dp = 2.5.dp,
    wavelength: Dp = 18.dp,
    gapWidth: Dp = 4.dp,
    animate: Boolean = true,
) {
    val wavePath = remember { Path() }
    val rawProgress = progress?.invoke()?.coerceIn(0f, 1f)
    val shouldWave =
        animate && (rawProgress == null || (rawProgress > 0.005f && rawProgress < 0.995f))

    val phase =
        if (shouldWave) {
            val transition = rememberInfiniteTransition(label = "WavyProgressPhase")
            val animated by transition.animateFloat(
                initialValue = 0f,
                targetValue = (2f * PI).toFloat(),
                animationSpec =
                    infiniteRepeatable(
                        animation = tween(durationMillis = 900, easing = LinearEasing),
                        repeatMode = RepeatMode.Restart,
                    ),
                label = "WavyProgressPhaseValue",
            )
            animated
        } else {
            0f
        }

    val animatedAmplitudeFactor by animateFloatAsState(
        targetValue = if (shouldWave) 1f else 0f,
        animationSpec = tween(durationMillis = 220),
        label = "WavyProgressAmplitude",
    )

    val indeterminateOffset =
        if (rawProgress == null && animate) {
            val transition = rememberInfiniteTransition(label = "WavyIndeterminateOffset")
            val animated by transition.animateFloat(
                initialValue = -0.35f,
                targetValue = 1.0f,
                animationSpec =
                    infiniteRepeatable(
                        animation = tween(durationMillis = 1250, easing = LinearEasing),
                        repeatMode = RepeatMode.Restart,
                    ),
                label = "WavyIndeterminateOffsetValue",
            )
            animated
        } else {
            0f
        }

    val minHeight = strokeWidth + (amplitude * 2f) + 2.dp

    Canvas(
        modifier =
            modifier
                .fillMaxWidth()
                .height(minHeight),
    ) {
        val strokePx = strokeWidth.toPx()
        val halfStroke = strokePx / 2f
        val centerY = size.height / 2f
        val startX = halfStroke
        val endX = (size.width - halfStroke).coerceAtLeast(startX)
        val usableWidth = endX - startX
        if (usableWidth <= 0f) return@Canvas

        val ampPx =
            amplitude.toPx()
                .coerceAtMost((size.height - strokePx) / 2f) * animatedAmplitudeFactor
        val wavelengthPx = wavelength.toPx().coerceAtLeast(4f)
        val gapPx = gapWidth.toPx()
        val waveStepPx = (wavelengthPx / 12f).coerceIn(2f, 6f)

        val activeStartX: Float
        val activeEndX: Float
        if (rawProgress != null) {
            activeStartX = startX
            activeEndX = startX + usableWidth * rawProgress
        } else {
            val segWidth = usableWidth * 0.42f
            val rawStart = startX + usableWidth * indeterminateOffset
            activeStartX = rawStart.coerceIn(startX, endX)
            activeEndX = (rawStart + segWidth).coerceIn(startX, endX)
        }

        // Draw flat background track(s)
        if (rawProgress != null) {
            val trackStartX = (activeEndX + if (rawProgress > 0.005f) gapPx else 0f).coerceAtMost(endX)
            if (trackStartX < endX) {
                drawLine(
                    color = trackColor,
                    start = Offset(trackStartX, centerY),
                    end = Offset(endX, centerY),
                    strokeWidth = strokePx,
                    cap = StrokeCap.Round,
                )
            }
            // Subtle end stop indicator dot (matches Material 3 Expressive linear indicator)
            if (rawProgress < 0.995f) {
                drawCircle(
                    color = color.copy(alpha = 0.72f),
                    radius = (strokePx * 0.48f).coerceAtLeast(1.5f),
                    center = Offset(endX, centerY),
                )
            }
        } else {
            drawLine(
                color = trackColor,
                start = Offset(startX, centerY),
                end = Offset(endX, centerY),
                strokeWidth = strokePx,
                cap = StrokeCap.Round,
            )
        }

        // Draw active wavy segment
        if (activeEndX > activeStartX + 0.5f) {
            wavePath.reset()
            val segmentLength = activeEndX - activeStartX
            val edgeTaperPx = (wavelengthPx * 0.35f).coerceAtMost(segmentLength / 2f)
            var x = activeStartX
            var isFirst = true
            while (true) {
                val clampedX = x.coerceAtMost(activeEndX)
                val distFromStart = clampedX - activeStartX
                val distFromEnd = activeEndX - clampedX
                val edgeFactor =
                    if (edgeTaperPx > 0.5f) {
                        minOf(distFromStart / edgeTaperPx, distFromEnd / edgeTaperPx, 1f).coerceIn(0f, 1f)
                    } else {
                        1f
                    }
                val angle = ((clampedX - startX) / wavelengthPx) * (2f * PI.toFloat()) - phase
                val y = centerY + sin(angle) * ampPx * edgeFactor
                if (isFirst) {
                    wavePath.moveTo(clampedX, y)
                    isFirst = false
                } else {
                    wavePath.lineTo(clampedX, y)
                }
                if (clampedX >= activeEndX) break
                x += waveStepPx
            }
            drawPath(
                path = wavePath,
                color = color,
                style =
                    Stroke(
                        width = strokePx,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
            )
        }
    }
}
