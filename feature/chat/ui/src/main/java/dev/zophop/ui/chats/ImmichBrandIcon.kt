package dev.zophop.ui.chats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Vector-drawn 5-petal Immich brand mark for chat pickers and setup headers.
 */
@Composable
internal fun ImmichBrandIcon(
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f
        val cy = h / 2f
        val r = minOf(w, h) / 2f

        // Official Immich 5-petal palette (red, pink, yellow, green, blue)
        val petals =
            listOf(
                Color(0xFFFA2921) to 0f,
                Color(0xFFED79B5) to 72f,
                Color(0xFFFFB400) to 144f,
                Color(0xFF18C249) to 216f,
                Color(0xFF1E83F7) to 288f,
            )

        petals.forEach { (color, angle) ->
            rotate(degrees = angle, pivot = Offset(cx, cy)) {
                val path =
                    Path().apply {
                        moveTo(cx, cy - r * 0.16f)
                        cubicTo(
                            cx - r * 0.36f,
                            cy - r * 0.28f,
                            cx - r * 0.44f,
                            cy - r * 0.72f,
                            cx - r * 0.10f,
                            cy - r * 0.92f,
                        )
                        cubicTo(
                            cx + r * 0.20f,
                            cy - r * 1.05f,
                            cx + r * 0.50f,
                            cy - r * 0.78f,
                            cx + r * 0.36f,
                            cy - r * 0.44f,
                        )
                        cubicTo(
                            cx + r * 0.28f,
                            cy - r * 0.24f,
                            cx + r * 0.14f,
                            cy - r * 0.14f,
                            cx,
                            cy - r * 0.16f,
                        )
                        close()
                    }
                drawPath(path = path, color = color)
            }
        }
    }
}
