package dev.zophop.core.ui.chat.widgets

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

val BUBBLE_TAIL_WIDTH: Dp = 7.dp
val BUBBLE_TAIL_HEIGHT: Dp = 11.dp
val BUBBLE_CORNER_RADIUS: Dp = 11.dp

class WhatsAppBubbleShape(
    private val isOutgoing: Boolean,
    private val hasTail: Boolean,
    private val cornerRadius: Dp = BUBBLE_CORNER_RADIUS,
    private val tailWidth: Dp = BUBBLE_TAIL_WIDTH,
    private val tailHeight: Dp = BUBBLE_TAIL_HEIGHT,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        if (!hasTail) {
            val r = with(density) { cornerRadius.toPx() }
            val path =
                Path().apply {
                    addRoundRect(
                        RoundRect(
                            left = 0f,
                            top = 0f,
                            right = size.width,
                            bottom = size.height,
                            radiusX = r,
                            radiusY = r,
                        ),
                    )
                }
            return Outline.Generic(path)
        }

        val w = size.width
        val h = size.height
        val tw = with(density) { tailWidth.toPx() }.coerceAtMost(w * 0.25f)
        val th = with(density) { tailHeight.toPx() }.coerceAtMost(h * 0.6f)
        val r = with(density) { cornerRadius.toPx() }.coerceAtMost(minOf((w - tw) / 2f, h / 2f))
        val tipR = with(density) { 2.dp.toPx() }

        val path =
            Path().apply {
                if (isOutgoing) {
                    val bodyRight = w - tw
                    moveTo(r, 0f)
                    lineTo(w - tipR, 0f)
                    quadraticTo(w, 0f, w - tipR * 0.6f, tipR * 1.1f)
                    cubicTo(
                        w - tw * 0.25f,
                        th * 0.45f,
                        bodyRight,
                        th * 0.72f,
                        bodyRight,
                        th,
                    )
                    lineTo(bodyRight, h - r)
                    arcTo(Rect(bodyRight - 2 * r, h - 2 * r, bodyRight, h), 0f, 90f, false)
                    arcTo(Rect(0f, h - 2 * r, 2 * r, h), 90f, 90f, false)
                    arcTo(Rect(0f, 0f, 2 * r, 2 * r), 180f, 90f, false)
                    close()
                } else {
                    val bodyLeft = tw
                    moveTo(bodyLeft, th)
                    cubicTo(
                        bodyLeft,
                        th * 0.72f,
                        tw * 0.25f,
                        th * 0.45f,
                        tipR * 0.6f,
                        tipR * 1.1f,
                    )
                    quadraticTo(0f, 0f, tipR, 0f)
                    lineTo(w - r, 0f)
                    arcTo(Rect(w - 2 * r, 0f, w, 2 * r), -90f, 90f, false)
                    arcTo(Rect(w - 2 * r, h - 2 * r, w, h), 0f, 90f, false)
                    arcTo(Rect(bodyLeft, h - 2 * r, bodyLeft + 2 * r, h), 90f, 90f, false)
                    lineTo(bodyLeft, th)
                    close()
                }
            }
        return Outline.Generic(path)
    }
}

fun resolveBubbleShape(
    isOutgoing: Boolean,
    isFirstInGroup: Boolean,
): Shape =
    WhatsAppBubbleShape(
        isOutgoing = isOutgoing,
        hasTail = isFirstInGroup,
    )
