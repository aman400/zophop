package dev.zophop.feature.location.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import dev.zophop.data.PeerProfileImageStore
import java.util.Locale
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin

internal object MapMarkerBitmapHelper {
    private const val MARKER_WIDTH_PX = 144
    private const val MARKER_HEIGHT_PX = 182
    private const val HEAD_RADIUS_PX = 54f
    private const val TOP_PADDING_PX = 12f
    private const val WHITE_RING_THICKNESS_PX = 6f
    private const val OUTER_COLOR_BORDER_PX = 6f
    private const val TIP_BOTTOM_MARGIN_PX = 10f

    fun createUserMarkerBitmap(
        context: Context,
        displayName: String,
        avatarUri: String,
        peerId: String,
        isLiveActive: Boolean,
    ): Bitmap {
        val photo =
            loadAvatarBitmap(
                context = context,
                displayName = displayName,
                avatarUri = avatarUri,
                peerId = peerId,
            )
        val out = Bitmap.createBitmap(MARKER_WIDTH_PX, MARKER_HEIGHT_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val centerX = MARKER_WIDTH_PX / 2f
        val centerY = TOP_PADDING_PX + HEAD_RADIUS_PX
        val tipY = MARKER_HEIGHT_PX - TIP_BOTTOM_MARGIN_PX

        // Ground contact ellipse shadow directly under the pin tip
        val groundShadowPaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(72, 0, 0, 0)
                maskFilter = BlurMaskFilter(6f, BlurMaskFilter.Blur.NORMAL)
            }
        canvas.drawOval(
            RectF(centerX - 18f, tipY - 5f, centerX + 18f, tipY + 6f),
            groundShadowPaint,
        )

        val pinPath = buildSmoothTeardropPath(centerX, centerY, HEAD_RADIUS_PX, tipY)

        // Soft ambient drop shadow behind pin body
        val bodyShadowPaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(78, 0, 0, 0)
                maskFilter = BlurMaskFilter(9f, BlurMaskFilter.Blur.NORMAL)
            }
        canvas.save()
        canvas.translate(0f, 3f)
        canvas.drawPath(pinPath, bodyShadowPaint)
        canvas.restore()

        // Teardrop body with subtle vertical gradient
        val topColor =
            if (isLiveActive) Color.rgb(16, 185, 129) else Color.rgb(59, 130, 246)
        val bottomColor =
            if (isLiveActive) Color.rgb(5, 150, 105) else Color.rgb(29, 78, 216)
        val bodyPaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader =
                    LinearGradient(
                        centerX,
                        centerY - HEAD_RADIUS_PX,
                        centerX,
                        tipY,
                        topColor,
                        bottomColor,
                        Shader.TileMode.CLAMP,
                    )
            }
        canvas.drawPath(pinPath, bodyPaint)

        // Crisp subtle rim around pin body for contrast on bright/dark map tiles
        val rimPaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2f
                color = Color.argb(190, 255, 255, 255)
            }
        canvas.drawPath(pinPath, rimPaint)

        // Inner white frame around avatar
        val whiteRadius = HEAD_RADIUS_PX - OUTER_COLOR_BORDER_PX
        val whitePaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
            }
        canvas.drawCircle(centerX, centerY, whiteRadius, whitePaint)

        // Avatar photo or initials inside the pin head
        val avatarRadius = whiteRadius - WHITE_RING_THICKNESS_PX
        if (photo != null) {
            drawCroppedCircleBitmap(canvas, photo, centerX, centerY, avatarRadius)
        } else {
            drawInitialsCircle(canvas, displayName, centerX, centerY, avatarRadius, isLiveActive)
        }

        // Small crisp inner ring around avatar edge for polish
        val innerEdgePaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1.5f
                color = Color.argb(28, 0, 0, 0)
            }
        canvas.drawCircle(centerX, centerY, avatarRadius, innerEdgePaint)

        return out
    }

    /**
     * Builds a mathematically tangent teardrop silhouette from the circular head to [tipY]
     * with a tiny rounded tip so there are no shoulder kinks or sharp aliasing.
     */
    private fun buildSmoothTeardropPath(
        centerX: Float,
        centerY: Float,
        radius: Float,
        tipY: Float,
    ): Path {
        val distanceToTip = tipY - centerY
        val cosTheta = (radius / distanceToTip).coerceIn(0.1f, 0.95f)
        val thetaRad = acos(cosTheta.toDouble())
        val thetaDeg = Math.toDegrees(thetaRad).toFloat()

        // Sweep clockwise from left tangent (90 + theta) over the top (270) to right tangent (90 - theta)
        val startAngleDeg = 90f + thetaDeg
        val sweepDeg = 360f - 2f * thetaDeg

        val rightAngleRad = Math.toRadians((90f - thetaDeg).toDouble())
        val rightTangentX = centerX + radius * cos(rightAngleRad).toFloat()
        val rightTangentY = centerY + radius * sin(rightAngleRad).toFloat()
        val leftTangentX = centerX - (rightTangentX - centerX)
        val leftTangentY = rightTangentY

        val oval = RectF(centerX - radius, centerY - radius, centerX + radius, centerY + radius)
        return Path().apply {
            arcTo(oval, startAngleDeg, sweepDeg, true)
            // Smooth tangent curve from right tangent down to slightly rounded tip
            cubicTo(
                rightTangentX - (rightTangentX - centerX) * 0.25f,
                rightTangentY + (tipY - rightTangentY) * 0.25f,
                centerX + 4f,
                tipY - 4f,
                centerX,
                tipY,
            )
            // Symmetric curve from tip back up to left tangent
            cubicTo(
                centerX - 4f,
                tipY - 4f,
                leftTangentX + (centerX - leftTangentX) * 0.25f,
                leftTangentY + (tipY - leftTangentY) * 0.25f,
                leftTangentX,
                leftTangentY,
            )
            close()
        }
    }

    private fun loadAvatarBitmap(
        context: Context,
        displayName: String,
        avatarUri: String,
        peerId: String,
    ): Bitmap? {
        if (avatarUri.isBlank() && peerId.isBlank()) return null
        val path =
            PeerProfileImageStore.resolvePeerImagePath(
                context = context,
                pathOrUri = avatarUri,
                peerId = peerId,
                name = displayName,
            )
        if (path.isBlank()) return null
        return PeerProfileImageStore.loadBitmap(context, path, maxDimPx = 160)
    }

    private fun drawCroppedCircleBitmap(
        canvas: Canvas,
        source: Bitmap,
        centerX: Float,
        centerY: Float,
        radius: Float,
    ) {
        val diameter = radius * 2f
        val scale = maxOf(diameter / source.width, diameter / source.height)
        val dx = centerX - (source.width * scale) / 2f
        val dy = centerY - (source.height * scale) / 2f
        val matrix =
            Matrix().apply {
                setScale(scale, scale)
                postTranslate(dx, dy)
            }
        val shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        shader.setLocalMatrix(matrix)
        val paint =
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                this.shader = shader
            }
        canvas.drawCircle(centerX, centerY, radius, paint)
    }

    private fun drawInitialsCircle(
        canvas: Canvas,
        displayName: String,
        centerX: Float,
        centerY: Float,
        radius: Float,
        isLiveActive: Boolean,
    ) {
        val topColor = if (isLiveActive) Color.rgb(16, 185, 129) else Color.rgb(59, 130, 246)
        val bottomColor = if (isLiveActive) Color.rgb(4, 120, 87) else Color.rgb(30, 64, 175)
        val bgPaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader =
                    LinearGradient(
                        centerX,
                        centerY - radius,
                        centerX,
                        centerY + radius,
                        topColor,
                        bottomColor,
                        Shader.TileMode.CLAMP,
                    )
            }
        canvas.drawCircle(centerX, centerY, radius, bgPaint)

        val initials = computeInitials(displayName)
        val textPaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = radius * 0.88f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
        val bounds = RectF(centerX - radius, centerY - radius, centerX + radius, centerY + radius)
        val baseline = bounds.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(initials, centerX, baseline, textPaint)
    }

    private fun computeInitials(name: String): String {
        val parts = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return when {
            parts.isEmpty() -> "?"
            parts.size == 1 -> parts[0].take(2).uppercase(Locale.ROOT)
            else -> "${parts.first().first()}${parts.last().first()}".uppercase(Locale.ROOT)
        }
    }
}
