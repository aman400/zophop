package dev.zophop.ui.chats

import android.graphics.Bitmap
import android.graphics.RectF
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.zophop.data.PeerProfileImageStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val ADAPTIVE_ICON_SAFE_ZONE_RATIO = 72f / 108f

internal fun computeCropFrameSizePx(
    viewportWidthPx: Float,
    viewportHeightPx: Float,
    isCover: Boolean,
): Pair<Float, Float> {
    if (viewportWidthPx <= 0f || viewportHeightPx <= 0f) return 1f to 1f
    return if (isCover) {
        val targetAspect = PeerProfileImageStore.COVER_ASPECT_RATIO
        var w = viewportWidthPx * 0.90f
        var h = w / targetAspect
        val maxH = viewportHeightPx * 0.78f
        if (h > maxH) {
            h = maxH
            w = h * targetAspect
        }
        w.coerceAtLeast(1f) to h.coerceAtLeast(1f)
    } else {
        val side = (minOf(viewportWidthPx, viewportHeightPx) * 0.82f).coerceAtLeast(1f)
        side to side
    }
}

internal fun computeNormalizedCropRect(
    imageWidthPx: Float,
    imageHeightPx: Float,
    cropWidthPx: Float,
    cropHeightPx: Float,
    zoom: Float,
    offsetX: Float,
    offsetY: Float,
): RectF {
    val safeImgW = imageWidthPx.coerceAtLeast(1f)
    val safeImgH = imageHeightPx.coerceAtLeast(1f)
    val safeCropW = cropWidthPx.coerceAtLeast(1f)
    val safeCropH = cropHeightPx.coerceAtLeast(1f)
    val baseScale = maxOf(safeCropW / safeImgW, safeCropH / safeImgH)
    val dispW = safeImgW * baseScale * zoom.coerceAtLeast(1f)
    val dispH = safeImgH * baseScale * zoom.coerceAtLeast(1f)

    val maxOffX = ((dispW - safeCropW) / 2f).coerceAtLeast(0f)
    val maxOffY = ((dispH - safeCropH) / 2f).coerceAtLeast(0f)
    val clampedX = offsetX.coerceIn(-maxOffX, maxOffX)
    val clampedY = offsetY.coerceIn(-maxOffY, maxOffY)

    val cropLeftPx = (dispW - safeCropW) / 2f - clampedX
    val cropTopPx = (dispH - safeCropH) / 2f - clampedY
    val left = (cropLeftPx / dispW).coerceIn(0f, 1f)
    val top = (cropTopPx / dispH).coerceIn(0f, 1f)
    val right = ((cropLeftPx + safeCropW) / dispW).coerceIn(left, 1f)
    val bottom = ((cropTopPx + safeCropH) / dispH).coerceIn(top, 1f)
    return RectF(left, top, right, bottom)
}

@Composable
fun ProfileImageCropDialog(
    sourceUri: Uri,
    isCover: Boolean,
    isSaving: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (RectF) -> Unit,
) {
    val context = LocalContext.current
    val previewBitmap by produceState<Bitmap?>(initialValue = null, sourceUri) {
        value =
            withContext(Dispatchers.IO) {
                PeerProfileImageStore.loadOrientedBitmapForCrop(context, sourceUri, maxDimPx = 1600)
            }
    }

    var zoom by remember(sourceUri, isCover) { mutableFloatStateOf(1f) }
    var offsetX by remember(sourceUri, isCover) { mutableFloatStateOf(0f) }
    var offsetY by remember(sourceUri, isCover) { mutableFloatStateOf(0f) }

    Dialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        properties =
            DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
    ) {
        Surface(
            modifier =
                Modifier
                    .fillMaxSize()
                    .testTag("profile_image_crop_dialog"),
            color = Color.Black,
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding(),
            ) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onDismiss,
                        enabled = !isSaving,
                        modifier = Modifier.testTag("crop_cancel_btn"),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Cancel",
                            tint = Color.White,
                        )
                    }
                    Text(
                        text = if (isCover) "Adjust Cover Photo" else "Adjust Profile Photo",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            zoom = 1f
                            offsetX = 0f
                            offsetY = 0f
                        },
                        enabled = !isSaving && (zoom != 1f || offsetX != 0f || offsetY != 0f),
                        modifier = Modifier.testTag("crop_reset_btn"),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Reset", color = Color.White)
                    }
                }

                BoxWithConstraints(
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    val density = LocalDensity.current
                    val viewportW = with(density) { maxWidth.toPx() }
                    val viewportH = with(density) { maxHeight.toPx() }
                    val (cropW, cropH) =
                        remember(viewportW, viewportH, isCover) {
                            computeCropFrameSizePx(viewportW, viewportH, isCover)
                        }

                    val currentBitmap = previewBitmap
                    if (currentBitmap == null) {
                        CircularProgressIndicator(color = Color.White)
                    } else {
                        val imgW = currentBitmap.width.toFloat().coerceAtLeast(1f)
                        val imgH = currentBitmap.height.toFloat().coerceAtLeast(1f)
                        val baseScale = maxOf(cropW / imgW, cropH / imgH)
                        val imageBitmap = remember(currentBitmap) { currentBitmap.asImageBitmap() }
                        val baseWidthDp = with(density) { (imgW * baseScale).toDp() }
                        val baseHeightDp = with(density) { (imgH * baseScale).toDp() }

                        Box(
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .pointerInput(currentBitmap, cropW, cropH) {
                                        detectTransformGestures { _, pan, gestureZoom, _ ->
                                            val nextZoom = (zoom * gestureZoom).coerceIn(1f, 4f)
                                            val dispW = imgW * baseScale * nextZoom
                                            val dispH = imgH * baseScale * nextZoom
                                            val maxOffX = ((dispW - cropW) / 2f).coerceAtLeast(0f)
                                            val maxOffY = ((dispH - cropH) / 2f).coerceAtLeast(0f)
                                            zoom = nextZoom
                                            offsetX = (offsetX + pan.x).coerceIn(-maxOffX, maxOffX)
                                            offsetY = (offsetY + pan.y).coerceIn(-maxOffY, maxOffY)
                                        }
                                    },
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(
                                bitmap = imageBitmap,
                                contentDescription = null,
                                contentScale = ContentScale.FillBounds,
                                modifier =
                                    Modifier
                                        .size(baseWidthDp, baseHeightDp)
                                        .graphicsLayer {
                                            scaleX = zoom
                                            scaleY = zoom
                                            translationX = offsetX
                                            translationY = offsetY
                                        },
                            )

                            Canvas(
                                modifier =
                                    Modifier
                                        .fillMaxSize()
                                        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen),
                            ) {
                                drawRect(color = Color.Black.copy(alpha = 0.65f))
                                val left = (size.width - cropW) / 2f
                                val top = (size.height - cropH) / 2f
                                if (isCover) {
                                    val cornerPx = 12.dp.toPx()
                                    drawRoundRect(
                                        color = Color.Transparent,
                                        topLeft = Offset(left, top),
                                        size = Size(cropW, cropH),
                                        cornerRadius = CornerRadius(cornerPx, cornerPx),
                                        blendMode = BlendMode.Clear,
                                    )
                                    drawRoundRect(
                                        color = Color.White.copy(alpha = 0.9f),
                                        topLeft = Offset(left, top),
                                        size = Size(cropW, cropH),
                                        cornerRadius = CornerRadius(cornerPx, cornerPx),
                                        style = Stroke(width = 2.dp.toPx()),
                                    )
                                } else {
                                    val center = Offset(size.width / 2f, size.height / 2f)
                                    val radius = cropW / 2f
                                    drawCircle(
                                        color = Color.Transparent,
                                        radius = radius,
                                        center = center,
                                        blendMode = BlendMode.Clear,
                                    )
                                    drawCircle(
                                        color = Color.White.copy(alpha = 0.9f),
                                        radius = radius,
                                        center = center,
                                        style = Stroke(width = 2.dp.toPx()),
                                    )
                                    // Subtle inner safe-zone guide for home screen adaptive shortcut icons
                                    drawCircle(
                                        color = Color.White.copy(alpha = 0.35f),
                                        radius = radius * ADAPTIVE_ICON_SAFE_ZONE_RATIO,
                                        center = center,
                                        style = Stroke(width = 1.dp.toPx()),
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier =
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .background(Color.Black.copy(alpha = 0.55f))
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text =
                                if (isCover) {
                                    "Pinch & drag to align 16:9 cover"
                                } else {
                                    "Pinch & drag to center face"
                                },
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.8f),
                        )
                        Button(
                            onClick = {
                                val bmp = previewBitmap ?: return@Button
                                val rect =
                                    computeNormalizedCropRect(
                                        imageWidthPx = bmp.width.toFloat(),
                                        imageHeightPx = bmp.height.toFloat(),
                                        cropWidthPx = cropW,
                                        cropHeightPx = cropH,
                                        zoom = zoom,
                                        offsetX = offsetX,
                                        offsetY = offsetY,
                                    )
                                onConfirm(rect)
                            },
                            enabled = !isSaving && previewBitmap != null,
                            modifier = Modifier.testTag("crop_save_btn"),
                        ) {
                            if (isSaving) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Save")
                            }
                        }
                    }
                }
            }
        }
    }
}
