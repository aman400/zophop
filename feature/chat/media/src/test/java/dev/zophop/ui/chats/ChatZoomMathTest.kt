package dev.zophop.ui.chats

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.colorspace.ColorSpace
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatZoomMathTest {
    private class FakeImageBitmap(
        override val width: Int,
        override val height: Int,
    ) : ImageBitmap {
        override val colorSpace: ColorSpace = ColorSpaces.Srgb
        override val hasAlpha: Boolean = false
        override val config: ImageBitmapConfig = ImageBitmapConfig.Argb8888

        override fun readPixels(
            buffer: IntArray,
            startX: Int,
            startY: Int,
            width: Int,
            height: Int,
            bufferOffset: Int,
            stride: Int,
        ) = Unit

        override fun prepareToDraw() = Unit
    }

    @Test
    fun computeZoomedOffset_preservesFocalPointAroundCentroid() {
        val container = IntSize(1000, 1000)
        // Centroid is 200px to the right of center (700, 500)
        val offset =
            computeZoomedOffset(
                currentScale = 1f,
                nextScale = 2f,
                currentOffset = Offset.Zero,
                centroid = Offset(700f, 500f),
                pan = Offset.Zero,
                containerSize = container,
            )
        // Content point at +200 scales to +400, so translation must be -200 to keep it under +200
        assertEquals(-200f, offset.x, 0.01f)
        assertEquals(0f, offset.y, 0.01f)
    }

    @Test
    fun computeZoomedOffset_resetsToZeroAtOrBelowThreshold() {
        val offset =
            computeZoomedOffset(
                currentScale = 2f,
                nextScale = 1.01f,
                currentOffset = Offset(120f, -80f),
                centroid = Offset(300f, 300f),
                pan = Offset(15f, 15f),
                containerSize = IntSize(1000, 1000),
            )
        assertEquals(Offset.Zero, offset)
    }

    @Test
    fun clampPhotoZoomOffset_clampsToFittedBitmapBounds() {
        val container = IntSize(1000, 2000)
        // Wide landscape photo 2000x1000 -> fitted size is 1000x500
        val widePhoto = FakeImageBitmap(width = 2000, height = 1000)
        // At 2x zoom: rendered width = 2000 (>1000 -> maxPanX = 500), rendered height = 1000 (<2000 -> maxPanY = 0)
        val clampedWide =
            clampPhotoZoomOffset(
                offset = Offset(900f, 400f),
                scale = 2f,
                containerSize = container,
                bitmap = widePhoto,
            )
        assertEquals(500f, clampedWide.x, 0.01f)
        assertEquals(0f, clampedWide.y, 0.01f)
    }

    @Test
    fun clampPdfZoomOffset_clampsSymmetricallyWithinContainerBounds() {
        val container = IntSize(1000, 1600)
        // At 2.5x zoom: maxPanX = 1000 * 1.5 / 2 = 750, maxPanY = 1600 * 1.5 / 2 = 1200
        val clamped =
            clampPdfZoomOffset(
                offset = Offset(-1200f, 1500f),
                scale = 2.5f,
                containerSize = container,
            )
        assertEquals(-750f, clamped.x, 0.01f)
        assertEquals(1200f, clamped.y, 0.01f)
    }
}
