package dev.zophop.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zophop.core.ui.components.WavyLinearProgressIndicator
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.ChatTransferState
import dev.zophop.data.LiveLocationMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.Clip
import kotlin.time.Duration.Companion.milliseconds

@Composable
internal fun DesktopFileBubbleContent(
    container: DesktopAppContainer,
    message: ChatMessageEntity,
    payload: ChatRichPayload,
    caption: String,
    textColor: Color,
    metaColor: Color,
    accentColor: Color,
    linkColor: Color,
    isOutgoing: Boolean,
    isDark: Boolean,
    onOpenFile: () -> Unit,
) {
    val isPdf =
        payload.mimeType.equals("application/pdf", ignoreCase = true) ||
            payload.fileName.endsWith(".pdf", ignoreCase = true)
    val hasLocalFile =
        remember(payload.mediaId, payload.fileName, payload.transferStatus) {
            payload.mediaId.isNotBlank() && container.resolveMediaFile(payload.mediaId, payload.fileName)?.exists() == true
        }
    val canDownloadInP2p =
        !container.isCompanionMode &&
            !hasLocalFile &&
            payload.blobId.isNotBlank() &&
            payload.blobEncryptionKey.isNotBlank()
    val isDownloading = canDownloadInP2p && ChatTransferState.isActiveTransfer(payload)
    val isPaused = canDownloadInP2p && ChatTransferState.isPaused(payload)
    val isCancelled = canDownloadInP2p && ChatTransferState.isCancelled(payload)
    val isFailed = canDownloadInP2p && ChatTransferState.isFailed(payload)
    val pct =
        if (payload.totalChunks > 0) {
            ((payload.completedChunks * 100f) / payload.totalChunks.toFloat()).toInt().coerceIn(0, 100)
        } else {
            0
        }
    val ext = payload.fileName.substringAfterLast('.', "").uppercase(Locale.ROOT).take(5).ifBlank { if (isPdf) "PDF" else "FILE" }
    val cardBg =
        if (isOutgoing) {
            MaterialTheme.colorScheme.surface.copy(alpha = if (isDark) 0.24f else 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
        }
    val metaLabel =
        buildString {
            append(ext)
            append(" • ")
            append(ChatRichContentFormatter.formatByteSize(payload.sizeBytes))
            if (isPdf && payload.pageCount > 0) {
                append(" • ")
                append("${payload.pageCount} ${if (payload.pageCount == 1) "page" else "pages"}")
            }
            when {
                isDownloading -> append(" • Downloading $pct%")
                isPaused -> append(" • Paused ($pct%)")
                isCancelled -> append(" • Cancelled")
                isFailed -> append(" • Failed")
            }
        }
    val hasThumb = payload.thumbnailBase64.isNotEmpty()
    val cachedPdfThumb = remember(payload.mediaId, isPdf) { if (isPdf) DesktopMediaHelper.getCachedPayloadBitmap(payload) else null }
    val pdfThumb by
        produceState<ImageBitmap?>(initialValue = cachedPdfThumb, key1 = payload.mediaId, key2 = hasThumb, key3 = isPdf) {
            if (value == null && isPdf && (hasThumb || hasLocalFile)) {
                value = withContext(Dispatchers.IO) { DesktopMediaHelper.loadPayloadBitmap(container, payload) }
            }
        }

    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = cardBg,
            modifier =
                Modifier
                    .widthIn(min = 240.dp, max = 340.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable {
                        if (canDownloadInP2p) {
                            if (!isDownloading) container.startBlobDownload(message)
                        } else {
                            onOpenFile()
                        }
                    },
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (isPdf) {
                    Box(
                        modifier = Modifier.fillMaxWidth().height(110.dp).background(Color.White),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (pdfThumb != null) {
                            Image(bitmap = pdfThumb!!, contentDescription = "PDF preview", contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize())
                        } else {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = null, tint = Color(0xFFDC2626), modifier = Modifier.size(34.dp))
                        }
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = Color.Black.copy(alpha = 0.62f),
                            modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp),
                        ) {
                            Text(
                                text = if (payload.pageCount > 0) "${payload.pageCount}p" else "PDF",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (isPdf) Color(0xFFDC2626).copy(alpha = 0.14f) else accentColor.copy(alpha = 0.16f),
                        modifier = Modifier.size(38.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isPdf) Icons.Default.PictureAsPdf else Icons.AutoMirrored.Filled.InsertDriveFile,
                                contentDescription = null,
                                tint = if (isPdf) Color(0xFFDC2626) else accentColor,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            payload.fileName.ifBlank { "Attachment" },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = textColor,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(metaLabel, style = MaterialTheme.typography.labelSmall, color = metaColor)
                    }
                    if (canDownloadInP2p) {
                        if (!isDownloading && !isPaused) {
                            IconButton(
                                onClick = { container.startBlobDownload(message) },
                                modifier = Modifier.size(30.dp),
                            ) {
                                Icon(
                                    Icons.Default.Download,
                                    contentDescription = if (isCancelled || isFailed) "Retry download" else "Download file",
                                    tint = accentColor,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    } else {
                        IconButton(
                            onClick = { DesktopMediaHelper.saveMediaAs(container, payload) },
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(Icons.Default.Download, contentDescription = "Save file", tint = metaColor, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                if (isDownloading || isPaused) {
                    val isScrolling = LocalDesktopListScrolling.current
                    val transferLabel =
                        when {
                            isPaused && pct > 0 -> "Paused • $pct%"
                            isPaused -> "Paused"
                            pct > 0 -> "$pct%"
                            else -> "Starting..."
                        }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        WavyLinearProgressIndicator(
                            progress =
                                when {
                                    isPaused && pct <= 0 -> ({ 0f })
                                    pct > 0 -> ({ (pct / 100f).coerceIn(0f, 1f) })
                                    else -> null
                                },
                            color = accentColor,
                            trackColor = metaColor.copy(alpha = 0.22f),
                            strokeWidth = 2.5.dp,
                            amplitude = 2.dp,
                            wavelength = 16.dp,
                            animate = !isPaused && !isScrolling,
                            modifier = Modifier.weight(1f).widthIn(min = 48.dp),
                        )
                        Text(
                            text = transferLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.SemiBold,
                            color = accentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (isDownloading) {
                            IconButton(
                                onClick = { container.pauseBlobDownload(message) },
                                modifier = Modifier.size(26.dp),
                            ) {
                                Icon(Icons.Default.Pause, contentDescription = "Pause download", tint = accentColor, modifier = Modifier.size(16.dp))
                            }
                        } else {
                            IconButton(
                                onClick = { container.startBlobDownload(message) },
                                modifier = Modifier.size(26.dp),
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = "Resume download", tint = accentColor, modifier = Modifier.size(16.dp))
                            }
                        }
                        IconButton(
                            onClick = { container.cancelBlobDownload(message) },
                            modifier = Modifier.size(26.dp),
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Cancel download", tint = metaColor, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
        if (caption.isNotBlank()) {
            DesktopLinkifiedText(text = caption, textColor = textColor, linkColor = linkColor)
        }
    }
}

@Composable
internal fun DesktopAudioBubbleContent(
    container: DesktopAppContainer,
    message: ChatMessageEntity,
    payload: ChatRichPayload,
    textColor: Color,
    metaColor: Color,
    accentColor: Color,
    isOutgoing: Boolean,
    isDark: Boolean,
    onNotice: (String) -> Unit,
) {
    var isPlaying by remember(payload.mediaId) { mutableStateOf(false) }
    var isLoadingAudio by remember(payload.mediaId) { mutableStateOf(false) }
    var activeClip by remember(payload.mediaId) { mutableStateOf<Clip?>(null) }
    var jfxPlayer by remember(payload.mediaId) { mutableStateOf<DesktopJfxAudioPlayer?>(null) }
    var jfxStarted by remember(payload.mediaId) { mutableStateOf(false) }
    val playbackScope = rememberCoroutineScope()
    val cardBg =
        if (isOutgoing) {
            MaterialTheme.colorScheme.surface.copy(alpha = if (isDark) 0.24f else 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
        }
    DisposableEffect(payload.mediaId) {
        onDispose {
            runCatching {
                activeClip?.stop()
                activeClip?.close()
            }
            jfxPlayer?.release()
        }
    }
    val waveform =
        remember(payload.waveformSamples) {
            if (payload.waveformSamples.isNotEmpty()) {
                payload.waveformSamples.take(36)
            } else {
                listOf(25, 45, 70, 50, 30, 80, 65, 40, 55, 75, 35, 60, 45, 25, 70, 50, 35, 65, 80, 40, 30, 55, 45, 25)
            }
        }
    val hasLocalFile =
        remember(payload.mediaId, payload.fileName, payload.transferStatus) {
            payload.mediaId.isNotBlank() && container.resolveMediaFile(payload.mediaId, payload.fileName)?.exists() == true
        }
    val canDownloadInP2p =
        !container.isCompanionMode &&
            !hasLocalFile &&
            payload.blobId.isNotBlank() &&
            payload.blobEncryptionKey.isNotBlank()
    val isDownloading = canDownloadInP2p && ChatTransferState.isActiveTransfer(payload)
    val isPaused = canDownloadInP2p && ChatTransferState.isPaused(payload)
    val pct =
        if (payload.totalChunks > 0) {
            ((payload.completedChunks * 100f) / payload.totalChunks.toFloat()).toInt().coerceIn(0, 100)
        } else {
            0
        }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = cardBg,
        modifier = Modifier.widthIn(min = 240.dp, max = 320.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = accentColor.copy(alpha = 0.16f),
                modifier =
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable(enabled = !isLoadingAudio) {
                            if (canDownloadInP2p) {
                                if (isDownloading) {
                                    container.pauseBlobDownload(message)
                                } else {
                                    container.startBlobDownload(message)
                                }
                                return@clickable
                            }
                            if (isPlaying) {
                                runCatching { activeClip?.stop() }
                                jfxPlayer?.pause()
                                isPlaying = false
                                return@clickable
                            }
                            if (jfxStarted && jfxPlayer != null) {
                                jfxPlayer?.resume()
                                isPlaying = true
                                return@clickable
                            }
                            isLoadingAudio = true
                            playbackScope.launch {
                                val file = withContext(Dispatchers.IO) { container.resolveMediaFile(payload.mediaId, payload.fileName) }
                                if (file == null) {
                                    isLoadingAudio = false
                                    onNotice("Audio file not available locally")
                                    return@launch
                                }
                                if (DesktopJavaFxSupport.isAvailable()) {
                                    val player =
                                        jfxPlayer ?: DesktopJfxAudioPlayer(
                                            onFinished = {
                                                isPlaying = false
                                                jfxStarted = false
                                            },
                                            onError = {
                                                isPlaying = false
                                                jfxStarted = false
                                                playbackScope.launch(Dispatchers.IO) {
                                                    DesktopMediaHelper.openExternalFile(container, payload)
                                                }
                                            },
                                        ).also { jfxPlayer = it }
                                    val ok = withContext(Dispatchers.IO) { player.play(file) }
                                    isLoadingAudio = false
                                    if (ok) {
                                        jfxStarted = true
                                        isPlaying = true
                                        return@launch
                                    }
                                }
                                val result =
                                    withContext(Dispatchers.IO) {
                                        val clip =
                                            runCatching {
                                                AudioSystem.getAudioInputStream(file).use { stream ->
                                                    AudioSystem.getClip().apply {
                                                        open(stream)
                                                        start()
                                                    }
                                                }
                                            }.getOrNull()
                                        if (clip != null) {
                                            "ok" to clip
                                        } else {
                                            val opened = DesktopMediaHelper.openExternalFile(container, payload)
                                            (if (opened) "external" else "unsupported") to null
                                        }
                                    }
                                isLoadingAudio = false
                                when (result.first) {
                                    "unsupported" -> onNotice("Cannot play audio format on this system")
                                    "ok" -> {
                                        val newClip = result.second
                                        runCatching { activeClip?.close() }
                                        activeClip = newClip
                                        isPlaying = newClip != null
                                    }
                                }
                            }
                        },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (isLoadingAudio) {
                        CircularProgressIndicator(
                            color = accentColor,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp),
                        )
                    } else if (canDownloadInP2p) {
                        Icon(
                            when {
                                isDownloading -> Icons.Default.Pause
                                isPaused -> Icons.Default.PlayArrow
                                else -> Icons.Default.Download
                            },
                            contentDescription =
                                when {
                                    isDownloading -> "Pause download"
                                    isPaused -> "Resume download"
                                    else -> "Download audio"
                                },
                            tint = accentColor,
                            modifier = Modifier.size(22.dp),
                        )
                    } else {
                        Icon(
                            if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = accentColor,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Canvas(modifier = Modifier.fillMaxWidth().height(24.dp)) {
                    val barCount = waveform.size.coerceAtLeast(1)
                    val gap = 2.dp.toPx()
                    val barWidth = ((size.width - gap * (barCount - 1)) / barCount).coerceAtLeast(2f)
                    waveform.forEachIndexed { idx, amp ->
                        val frac = (amp.coerceIn(10, 100) / 100f)
                        val barH = (size.height * frac).coerceAtLeast(4f)
                        drawRoundRect(
                            color = if (isPlaying) accentColor else metaColor.copy(alpha = 0.45f),
                            topLeft = Offset(idx * (barWidth + gap), (size.height - barH) / 2f),
                            size = Size(barWidth, barH),
                            cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        when {
                            isDownloading -> "Downloading $pct%"
                            isPaused -> "Paused ($pct%)"
                            else -> ChatRichContentFormatter.formatAudioDuration(payload.durationMs)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = textColor.copy(alpha = 0.85f),
                    )
                    if (payload.sizeBytes > 0L) {
                        Text(
                            ChatRichContentFormatter.formatByteSize(payload.sizeBytes),
                            style = MaterialTheme.typography.labelSmall,
                            color = metaColor,
                        )
                    }
                }
            }
            if (canDownloadInP2p && (isDownloading || isPaused)) {
                IconButton(
                    onClick = { container.cancelBlobDownload(message) },
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Cancel download", tint = metaColor, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
internal fun DesktopContactBubbleContent(
    payload: ChatRichPayload,
    textColor: Color,
    metaColor: Color,
    accentColor: Color,
    isOutgoing: Boolean,
    isDark: Boolean,
    onSaveContact: () -> Unit,
) {
    val cardBg =
        if (isOutgoing) {
            MaterialTheme.colorScheme.surface.copy(alpha = if (isDark) 0.24f else 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
        }
    val initial = payload.displayName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = cardBg,
        modifier = Modifier.widthIn(min = 240.dp, max = 320.dp),
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(shape = CircleShape, color = accentColor.copy(alpha = 0.18f), modifier = Modifier.size(38.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(initial, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = accentColor)
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        payload.displayName.ifBlank { "Contact" },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = textColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (payload.organization.isNotBlank()) {
                        Text(payload.organization, style = MaterialTheme.typography.labelSmall, color = metaColor, maxLines = 1)
                    }
                }
            }
            payload.phones.forEach { phone ->
                Text(
                    if (phone.label.isNotBlank()) "${phone.label}: ${phone.value}" else phone.value,
                    style = MaterialTheme.typography.bodySmall,
                    color = textColor,
                )
            }
            payload.emails.forEach { email ->
                Text(email.value, style = MaterialTheme.typography.bodySmall, color = metaColor)
            }
            HorizontalDivider(thickness = 0.5.dp, color = metaColor.copy(alpha = 0.25f))
            TextButton(
                onClick = onSaveContact,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                modifier = Modifier.align(Alignment.End),
            ) {
                Icon(Icons.Default.PersonAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Save Contact (.vcf)", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Suppress("LongParameterList")
@Composable
internal fun DesktopLocationBubbleContent(
    payload: ChatRichPayload,
    caption: String,
    textColor: Color,
    metaColor: Color,
    accentColor: Color,
    linkColor: Color,
    isOutgoing: Boolean,
    isDark: Boolean,
    liveSession: DesktopLiveLocationSession? = null,
    markerTitle: String = if (isOutgoing) "You" else "",
    markerAvatarUri: String = "",
    onStopLiveSharing: (() -> Unit)? = null,
    onOpenMaps: () -> Unit,
) {
    val cardBg =
        if (isOutgoing) {
            MaterialTheme.colorScheme.surface.copy(alpha = if (isDark) 0.24f else 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
        }
    val effectiveLat = liveSession?.latitude?.takeIf { it != 0.0 } ?: payload.latitude
    val effectiveLng = liveSession?.longitude?.takeIf { it != 0.0 } ?: payload.longitude
    val effectiveAccuracy = liveSession?.accuracyMeters ?: payload.accuracyMeters
    val effectiveMode = liveSession?.mode?.ifBlank { payload.liveMode } ?: payload.liveMode
    val effectiveExpiresAtMs = liveSession?.expiresAtMs?.takeIf { it > 0L } ?: payload.liveExpiresAtMs
    val isLiveMessage = payload.liveSessionId.isNotBlank() || liveSession != null
    var nowMs by remember(payload.liveSessionId) { mutableStateOf(System.currentTimeMillis()) }
    val isLiveActive =
        liveSession?.isEffectivelyActive(nowMs)
            ?: (
                payload.isLiveActive &&
                    (effectiveMode != LiveLocationMode.TIMED || effectiveExpiresAtMs == 0L || nowMs < effectiveExpiresAtMs)
            )
    LaunchedEffect(isLiveMessage, isLiveActive, payload.liveSessionId) {
        if (isLiveMessage && isLiveActive) {
            while (true) {
                delay(15_000L.milliseconds)
                nowMs = System.currentTimeMillis()
            }
        }
    }
    val coords = ChatRichContentFormatter.formatCoordinates(effectiveLat, effectiveLng)
    val isApproximate = payload.isApproximate || liveSession?.isApproximate == true
    val effectiveMarkerTitle = markerTitle.ifBlank { payload.label.ifBlank { if (isLiveMessage) "Live Location" else "Location" } }

    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = cardBg,
            modifier = Modifier.widthIn(min = 250.dp, max = 340.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onOpenMaps),
        ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (effectiveLat != 0.0 || effectiveLng != 0.0) {
                    DesktopLocationMapPreview(
                        latitude = effectiveLat,
                        longitude = effectiveLng,
                        accuracyMeters = effectiveAccuracy,
                        isLiveActive = isLiveActive,
                        markerTitle = effectiveMarkerTitle,
                        markerAvatarUri = markerAvatarUri,
                        isDark = isDark,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(136.dp)
                                .clip(RoundedCornerShape(8.dp)),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        shape = CircleShape,
                        color = if (isLiveMessage && !isLiveActive) metaColor.copy(alpha = 0.14f) else accentColor.copy(alpha = 0.16f),
                        modifier = Modifier.size(34.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isLiveMessage) Icons.Default.LocationOn else Icons.Default.Place,
                                contentDescription = null,
                                tint = if (isLiveMessage && !isLiveActive) metaColor else accentColor,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            payload.label.ifBlank { if (isLiveMessage) "Live Location" else "Shared Location" },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = textColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val subtitle =
                            payload.address.takeIf { it.isNotBlank() && it != payload.label }
                                ?: if (isLiveMessage) {
                                    when {
                                        !isLiveActive -> "Location sharing ended"
                                        isApproximate -> "Approximate (~1 km)"
                                        else -> "Live GPS"
                                    }
                                } else {
                                    coords
                                }
                        Text(subtitle, style = MaterialTheme.typography.labelSmall, color = metaColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (isLiveMessage) {
                        val badge =
                            formatDesktopLiveBadgeText(
                                mode = effectiveMode,
                                isLiveActive = isLiveActive,
                                expiresAtMs = effectiveExpiresAtMs,
                                nowMs = nowMs,
                            )
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color =
                                if (isLiveActive) {
                                    accentColor.copy(alpha = 0.18f)
                                } else {
                                    metaColor.copy(alpha = 0.14f)
                                },
                        ) {
                            Text(
                                text = badge,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isLiveActive) accentColor else metaColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
                if (payload.address.isNotBlank() && payload.address != payload.label) {
                    Text(
                        text = payload.address,
                        style = MaterialTheme.typography.bodySmall,
                        color = metaColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (effectiveAccuracy > 0f) {
                    Text(
                        if (isApproximate) "Approximate (~1 km)" else "Accuracy ±${effectiveAccuracy.toInt()}m",
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        color = metaColor,
                    )
                }
                if (isOutgoing && isLiveMessage && isLiveActive && onStopLiveSharing != null) {
                    HorizontalDivider(thickness = 0.5.dp, color = metaColor.copy(alpha = 0.25f))
                    TextButton(
                        onClick = onStopLiveSharing,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                        modifier = Modifier.align(Alignment.End),
                    ) {
                        Text("Stop sharing", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
        if (caption.isNotBlank()) {
            DesktopLinkifiedText(text = caption, textColor = textColor, linkColor = linkColor)
        }
    }
}

@Composable
internal fun DesktopCallBubbleContent(
    payload: ChatRichPayload,
    fallbackBody: String,
    textColor: Color,
    metaColor: Color,
    accentColor: Color,
    isOutgoing: Boolean,
    isDark: Boolean,
    onCallBack: (isVideo: Boolean) -> Unit,
) {
    val outcome = payload.callOutcome.uppercase(Locale.ROOT)
    val isVideoCall =
        payload.callMediaType.equals("VIDEO", ignoreCase = true) ||
            fallbackBody.contains("video call", ignoreCase = true)
    val callKind = if (isVideoCall) "video call" else "voice call"
    val isMissedOrFailed = outcome == "MISSED" || outcome == "DECLINED" || outcome == "BUSY" || outcome == "FAILED"
    val icon =
        when {
            !isOutgoing && isMissedOrFailed -> Icons.AutoMirrored.Filled.CallMissed
            isVideoCall -> Icons.Default.Videocam
            isOutgoing -> Icons.AutoMirrored.Filled.CallMade
            outcome == "COMPLETED" || payload.callDurationSeconds > 0L -> Icons.AutoMirrored.Filled.CallReceived
            else -> Icons.Default.Call
        }
    val tintColor = if (!isOutgoing && isMissedOrFailed) MaterialTheme.colorScheme.error else accentColor
    val title =
        when (outcome) {
            "MISSED" -> if (isOutgoing) "Unanswered $callKind" else "Missed $callKind"
            "DECLINED" -> "Declined $callKind"
            "BUSY" -> "Line busy"
            "CANCELED" -> "Canceled $callKind"
            "FAILED" -> if (isVideoCall) "Video call failed" else "Call failed"
            else -> if (isOutgoing) "Outgoing $callKind" else "Incoming $callKind"
        }
    val subtitle =
        if (payload.callDurationSeconds > 0L) {
            ChatRichContentFormatter.formatCallDuration(payload.callDurationSeconds)
        } else {
            fallbackBody.ifBlank { "End-to-end encrypted" }
        }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color =
            if (isDark) {
                MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.72f)
            },
        modifier = Modifier.widthIn(min = 230.dp, max = 320.dp).clickable { onCallBack(isVideoCall) },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier.size(34.dp).clip(CircleShape).background(tintColor.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = tintColor, modifier = Modifier.size(18.dp))
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = textColor)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = metaColor)
            }
            IconButton(onClick = { onCallBack(isVideoCall) }, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = if (isVideoCall) Icons.Default.Videocam else Icons.Default.Call,
                    contentDescription = "Call back",
                    tint = accentColor,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
internal fun DesktopBlobTransferOverlay(
    payload: ChatRichPayload,
    onStartOrResume: () -> Unit,
    onPause: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDownloading = ChatTransferState.isActiveTransfer(payload)
    val isPaused = ChatTransferState.isPaused(payload)
    val isCancelledOrFailed = ChatTransferState.isCancelledOrFailed(payload)
    val pct =
        if (payload.totalChunks > 0) {
            ((payload.completedChunks * 100f) / payload.totalChunks.toFloat()).toInt().coerceIn(0, 100)
        } else {
            0
        }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = Color.Black.copy(alpha = 0.72f),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            when {
                isDownloading -> {
                    Text("$pct%", style = MaterialTheme.typography.labelSmall, color = Color.White)
                    Icon(
                        Icons.Default.Pause,
                        contentDescription = "Pause download",
                        tint = Color.White,
                        modifier = Modifier.size(16.dp).clickable(onClick = onPause),
                    )
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "Cancel download",
                        tint = Color.White,
                        modifier = Modifier.size(16.dp).clickable(onClick = onCancel),
                    )
                }
                isPaused -> {
                    Text("Paused $pct%", style = MaterialTheme.typography.labelSmall, color = Color.White)
                    Icon(
                        Icons.Default.PlayArrow,
                        contentDescription = "Resume download",
                        tint = Color.White,
                        modifier = Modifier.size(16.dp).clickable(onClick = onStartOrResume),
                    )
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "Cancel download",
                        tint = Color.White,
                        modifier = Modifier.size(16.dp).clickable(onClick = onCancel),
                    )
                }
                else -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.clickable(onClick = onStartOrResume),
                    ) {
                        Icon(
                            Icons.Default.Download,
                            contentDescription = if (isCancelledOrFailed) "Retry download" else "Download",
                            tint = Color.White,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            if (isCancelledOrFailed) "Retry" else "Download",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun DesktopTransferBadge(
    payload: ChatRichPayload,
    modifier: Modifier = Modifier,
) {
    val label =
        when {
            ChatTransferState.isFailed(payload) -> "Failed"
            ChatTransferState.isPaused(payload) -> "Paused"
            payload.totalChunks > 0 -> "${payload.completedChunks}/${payload.totalChunks}"
            else -> payload.transferStatus
        }
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = Color.Black.copy(alpha = 0.65f),
        modifier = modifier,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
        )
    }
}

@Composable
internal fun DesktopFailedRetryRow(
    errorMessage: String,
    onRetry: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(top = 2.dp),
    ) {
        Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(14.dp))
        Text(
            errorMessage.ifBlank { "Not delivered" },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 260.dp),
        )
        TextButton(onClick = onRetry, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text("Retry", style = MaterialTheme.typography.labelSmall)
        }
    }
}
