package dev.zophop.desktop

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.zophop.data.ChatChecklistBlock
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMarkdownParser
import dev.zophop.data.ChatMarkdownStyle
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.ChatTransferState
import dev.zophop.data.DecodedChatWire
import dev.zophop.data.LiveLocationMode
import dev.zophop.domain.model.AppJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.text.BreakIterator
import java.util.Base64
import java.util.Collections
import java.util.Locale
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import javax.imageio.stream.MemoryCacheImageOutputStream
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.Clip
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.tan
import kotlin.time.Duration.Companion.milliseconds
import org.jetbrains.skia.Image as SkiaImage

internal val BUBBLE_TAIL_WIDTH = 7.dp
private val BUBBLE_TAIL_HEIGHT = 11.dp
private val BUBBLE_CORNER_RADIUS = 11.dp
private const val PHOTO_CLUB_WINDOW_MS = 120_000L
private const val MAX_BITMAP_CACHE = 96
private const val MAX_FULL_BITMAP_CACHE = 12
private const val MAX_THUMBNAIL_DIM_PX = 320
private const val MAX_LINKIFY_TEXT_LENGTH = 32_768
private const val MAX_LINKIFY_MATCHES_PER_TYPE = 100
private const val COLLAPSED_MESSAGE_MAX_CHARS = 600
private const val COLLAPSED_MESSAGE_PREVIEW_CHARS = 480
private const val COLLAPSED_MESSAGE_MAX_LINES = 6
private val URL_REGEX = Regex("""https?://[^\s<>()"]+""")
private const val CODEPOINT_COMBINING_KEYCAP = 0x20E3
private const val CODEPOINT_ZWJ = 0x200D
private const val CODEPOINT_SMP_EMOJI_MIN = 0x1F004
private const val CODEPOINT_SMP_EMOJI_MAX = 0x1FAFF
private const val CODEPOINT_BMP_MISC_MIN = 0x2600
private const val CODEPOINT_BMP_DINGBAT_MAX = 0x27BF
private const val CODEPOINT_BMP_ARROW_STARS_MIN = 0x2B05
private const val CODEPOINT_BMP_ARROW_STARS_MAX = 0x2B55
private const val CODEPOINT_WATCH_MIN = 0x231A
private const val CODEPOINT_WATCH_MAX = 0x231B
private const val CODEPOINT_MEDIA_MIN = 0x23E9
private const val CODEPOINT_MEDIA_MAX = 0x23FA
private const val CODEPOINT_ASCII_NON_EMOJI_LIMIT = 0x2000
private const val MAX_LARGE_EMOJI_COUNT = 6
private const val EMOJI_ONE_SIZE_SP = 42f
private const val EMOJI_ONE_LINE_SP = 48f
private const val EMOJI_TWO_SIZE_SP = 34f
private const val EMOJI_TWO_LINE_SP = 40f
private const val EMOJI_THREE_SIZE_SP = 28f
private const val EMOJI_THREE_LINE_SP = 34f
private const val EMOJI_FEW_SIZE_SP = 22f
private const val EMOJI_FEW_LINE_SP = 28f

internal data class DesktopEmojiOnlyStyle(
    val count: Int,
    val fontSizeSp: Float,
    val lineHeightSp: Float,
)

internal fun analyzeDesktopEmojiOnlyMessage(body: String): DesktopEmojiOnlyStyle? {
    val trimmed = body.trim()
    val emojiCount = if (trimmed.isEmpty()) 0 else countEmojiOnlyGraphemes(trimmed)
    return when (emojiCount) {
        1 -> DesktopEmojiOnlyStyle(emojiCount, EMOJI_ONE_SIZE_SP, EMOJI_ONE_LINE_SP)
        2 -> DesktopEmojiOnlyStyle(emojiCount, EMOJI_TWO_SIZE_SP, EMOJI_TWO_LINE_SP)
        3 -> DesktopEmojiOnlyStyle(emojiCount, EMOJI_THREE_SIZE_SP, EMOJI_THREE_LINE_SP)
        in 4..MAX_LARGE_EMOJI_COUNT -> DesktopEmojiOnlyStyle(emojiCount, EMOJI_FEW_SIZE_SP, EMOJI_FEW_LINE_SP)
        else -> null
    }
}

private fun countEmojiOnlyGraphemes(trimmed: String): Int {
    val iterator = BreakIterator.getCharacterInstance().apply { setText(trimmed) }
    var start = iterator.first()
    var end = iterator.next()
    var emojiCount = 0
    while (end != BreakIterator.DONE) {
        val grapheme = trimmed.substring(start, end)
        if (!isWhitespaceOnly(grapheme)) {
            if (!isEmojiGrapheme(grapheme) || emojiCount >= MAX_LARGE_EMOJI_COUNT) {
                return 0
            }
            emojiCount++
        }
        start = end
        end = iterator.next()
    }
    return emojiCount
}

private fun isWhitespaceOnly(text: String): Boolean {
    var index = 0
    while (index < text.length) {
        val cp = text.codePointAt(index)
        if (!Character.isWhitespace(cp)) return false
        index += Character.charCount(cp)
    }
    return true
}

private fun isEmojiGrapheme(grapheme: String): Boolean {
    val codePoints =
        buildList {
            var index = 0
            while (index < grapheme.length) {
                val cp = grapheme.codePointAt(index)
                add(cp)
                index += Character.charCount(cp)
            }
        }
    if (codePoints.isEmpty()) return false
    val hasKeycap = CODEPOINT_COMBINING_KEYCAP in codePoints
    val hasZwj = CODEPOINT_ZWJ in codePoints
    val first = codePoints.first()
    val isAsciiKeycapBase = first in '0'.code..'9'.code || first == '#'.code || first == '*'.code
    return when {
        hasKeycap -> isAsciiKeycapBase
        isAsciiKeycapBase || first < CODEPOINT_ASCII_NON_EMOJI_LIMIT -> false
        hasZwj -> codePoints.any(::isStandaloneEmojiCodePoint)
        else -> isStandaloneEmojiCodePoint(first)
    }
}

private fun isStandaloneEmojiCodePoint(cp: Int): Boolean =
    cp in CODEPOINT_SMP_EMOJI_MIN..CODEPOINT_SMP_EMOJI_MAX ||
        cp in CODEPOINT_BMP_MISC_MIN..CODEPOINT_BMP_DINGBAT_MAX ||
        cp in CODEPOINT_BMP_ARROW_STARS_MIN..CODEPOINT_BMP_ARROW_STARS_MAX ||
        cp in CODEPOINT_WATCH_MIN..CODEPOINT_WATCH_MAX ||
        cp in CODEPOINT_MEDIA_MIN..CODEPOINT_MEDIA_MAX

internal data class DesktopChatPalette(
    val wallpaperBg: Color,
    val wallpaperDot: Color,
    val outgoingBubbleBg: Color,
    val outgoingBorder: Color,
    val outgoingText: Color,
    val outgoingMeta: Color,
    val outgoingLink: Color,
    val incomingBubbleBg: Color,
    val incomingBorder: Color,
    val incomingText: Color,
    val incomingMeta: Color,
    val incomingLink: Color,
    val dateSeparatorBg: Color,
    val composerFieldBg: Color,
    val accent: Color,
    val onAccent: Color,
)

@Composable
internal fun rememberDesktopChatPalette(isDark: Boolean): DesktopChatPalette {
    val cs = MaterialTheme.colorScheme
    return remember(isDark, cs) {
        DesktopChatPalette(
            wallpaperBg =
                if (isDark) {
                    lerp(cs.background, cs.surfaceVariant, 0.22f)
                } else {
                    lerp(cs.surfaceContainerLow, cs.background, 0.50f)
                },
            wallpaperDot = cs.primary.copy(alpha = if (isDark) 0.08f else 0.07f),
            outgoingBubbleBg =
                if (isDark) {
                    lerp(cs.primaryContainer, cs.primary, 0.08f)
                } else {
                    lerp(cs.primaryContainer, cs.surface, 0.10f)
                },
            outgoingBorder = cs.primary.copy(alpha = if (isDark) 0.18f else 0.20f),
            outgoingText = cs.onPrimaryContainer,
            outgoingMeta = cs.onPrimaryContainer.copy(alpha = 0.72f),
            outgoingLink =
                if (isDark) {
                    lerp(cs.primary, cs.onPrimaryContainer, 0.42f)
                } else {
                    cs.primary
                },
            incomingBubbleBg = if (isDark) lerp(cs.surface, cs.surfaceVariant, 0.45f) else cs.surface,
            incomingBorder = cs.outlineVariant.copy(alpha = if (isDark) 0.45f else 0.75f),
            incomingText = cs.onSurface,
            incomingMeta = cs.onSurfaceVariant,
            incomingLink = cs.primary,
            dateSeparatorBg = if (isDark) lerp(cs.surface, cs.surfaceVariant, 0.50f) else cs.surface,
            composerFieldBg = if (isDark) lerp(cs.surface, cs.surfaceVariant, 0.50f) else cs.surface,
            accent = cs.primary,
            onAccent = cs.onPrimary,
        )
    }
}

private class DesktopWhatsAppBubbleShape(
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
                    cubicTo(w - tw * 0.25f, th * 0.45f, bodyRight, th * 0.72f, bodyRight, th)
                    lineTo(bodyRight, h - r)
                    arcTo(Rect(bodyRight - 2 * r, h - 2 * r, bodyRight, h), 0f, 90f, false)
                    arcTo(Rect(0f, h - 2 * r, 2 * r, h), 90f, 90f, false)
                    arcTo(Rect(0f, 0f, 2 * r, 2 * r), 180f, 90f, false)
                    close()
                } else {
                    val bodyLeft = tw
                    moveTo(bodyLeft, th)
                    cubicTo(bodyLeft, th * 0.72f, tw * 0.25f, th * 0.45f, tipR * 0.6f, tipR * 1.1f)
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

internal fun resolveDesktopBubbleShape(
    isOutgoing: Boolean,
    isFirstInGroup: Boolean,
): Shape = DesktopWhatsAppBubbleShape(isOutgoing = isOutgoing, hasTail = isFirstInGroup)

internal sealed interface DesktopTimelineItem {
    val stableKey: String
    val anchorMessage: ChatMessageEntity
    val leadMessage: ChatMessageEntity
    val messageIds: Set<String>

    data class Single(
        val message: ChatMessageEntity,
    ) : DesktopTimelineItem {
        override val stableKey: String = message.id
        override val anchorMessage: ChatMessageEntity = message
        override val leadMessage: ChatMessageEntity = message
        override val messageIds: Set<String> = setOf(message.id)
    }

    data class PhotoAlbum(
        val items: List<Pair<ChatMessageEntity, ChatRichPayload>>,
    ) : DesktopTimelineItem {
        override val leadMessage: ChatMessageEntity = items.first().first
        override val anchorMessage: ChatMessageEntity = items.last().first
        override val stableKey: String = "album_${leadMessage.id}"
        override val messageIds: Set<String> = items.mapTo(mutableSetOf()) { it.first.id }
    }

    data class UnreadDivider(
        val firstUnreadMessage: ChatMessageEntity,
    ) : DesktopTimelineItem {
        override val stableKey: String = "unread_divider_${firstUnreadMessage.id}"
        override val anchorMessage: ChatMessageEntity = firstUnreadMessage
        override val leadMessage: ChatMessageEntity = firstUnreadMessage
        override val messageIds: Set<String> = emptySet()
    }
}

internal fun isDesktopWorkflowMessage(message: ChatMessageEntity): Boolean =
    message.workflowId.isNotBlank() ||
        message.workflowName.isNotBlank() ||
        message.executionId.isNotBlank() ||
        message.sourceType.equals("WORKFLOW", ignoreCase = true)

private fun canClubPhotos(
    prevMsg: ChatMessageEntity,
    prevPayload: ChatRichPayload,
    currMsg: ChatMessageEntity,
    currPayload: ChatRichPayload,
): Boolean {
    val sameSenderAndDir =
        prevMsg.direction == currMsg.direction &&
            prevMsg.sender.equals(currMsg.sender, ignoreCase = true)
    val sameDayAndNotWorkflow =
        isSameDesktopCalendarDay(prevMsg.timestamp, currMsg.timestamp) &&
            !isDesktopWorkflowMessage(prevMsg) &&
            !isDesktopWorkflowMessage(currMsg)
    val prevAlbumId = prevPayload.albumId.trim()
    val currAlbumId = currPayload.albumId.trim()
    val sameExplicitAlbum = prevAlbumId.isNotBlank() && prevAlbumId == currAlbumId
    val withinAutoWindow =
        prevAlbumId.isBlank() &&
            currAlbumId.isBlank() &&
            abs(currMsg.timestamp - prevMsg.timestamp) <= PHOTO_CLUB_WINDOW_MS
    val replyCompatible = currMsg.replyToMessageId.isBlank() || sameExplicitAlbum
    return sameSenderAndDir && sameDayAndNotWorkflow && replyCompatible && (sameExplicitAlbum || withinAutoWindow)
}

private const val MAX_PARSED_DESKTOP_PAYLOAD_CACHE = 256
private val parsedDesktopPayloadCache: MutableMap<String, ChatRichPayload?> =
    Collections.synchronizedMap(
        object : LinkedHashMap<String, ChatRichPayload?>(MAX_PARSED_DESKTOP_PAYLOAD_CACHE, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ChatRichPayload?>?): Boolean =
                size > MAX_PARSED_DESKTOP_PAYLOAD_CACHE
        },
    )

internal fun parseDesktopPayloadCached(payloadJson: String): ChatRichPayload? {
    if (payloadJson.isBlank()) return null
    parsedDesktopPayloadCache[payloadJson]?.let { return it }
    val parsed = ChatRichContentCodec.parsePayload(payloadJson)
    if (parsed != null) {
        parsedDesktopPayloadCache[payloadJson] = parsed
    }
    return parsed
}

internal fun buildDesktopTimelineItems(messages: List<ChatMessageEntity>): List<DesktopTimelineItem> {
    if (messages.isEmpty()) return emptyList()
    val uniqueMessages = messages.distinctBy { it.id }
    val result = mutableListOf<DesktopTimelineItem>()
    val pendingAlbum = mutableListOf<Pair<ChatMessageEntity, ChatRichPayload>>()
    val firstUnreadIncoming = uniqueMessages.firstOrNull { !it.isRead && it.direction == ChatDirection.INCOMING }

    fun flushPendingAlbum() {
        if (pendingAlbum.size >= 2) {
            result += DesktopTimelineItem.PhotoAlbum(pendingAlbum.toList())
        } else if (pendingAlbum.size == 1) {
            result += DesktopTimelineItem.Single(pendingAlbum.first().first)
        }
        pendingAlbum.clear()
    }

    for (msg in uniqueMessages) {
        if (firstUnreadIncoming != null && msg.id == firstUnreadIncoming.id) {
            flushPendingAlbum()
            result += DesktopTimelineItem.UnreadDivider(firstUnreadIncoming)
        }
        val photoPayload =
            if (!msg.isDeleted && msg.messageType.equals(ChatMessageType.PHOTO, ignoreCase = true)) {
                parseDesktopPayloadCached(msg.payloadJson)
            } else {
                null
            }
        if (photoPayload == null) {
            flushPendingAlbum()
            result += DesktopTimelineItem.Single(msg)
        } else if (pendingAlbum.isEmpty()) {
            pendingAlbum += msg to photoPayload
        } else {
            val (prevMsg, prevPayload) = pendingAlbum.last()
            if (canClubPhotos(prevMsg, prevPayload, msg, photoPayload)) {
                pendingAlbum += msg to photoPayload
            } else {
                flushPendingAlbum()
                pendingAlbum += msg to photoPayload
            }
        }
    }
    flushPendingAlbum()
    return result
}

internal object DesktopMediaHelper {
    private val bitmapCache: MutableMap<String, ImageBitmap> =
        Collections.synchronizedMap(
            object : LinkedHashMap<String, ImageBitmap>(MAX_BITMAP_CACHE, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean =
                    size > MAX_BITMAP_CACHE
            },
        )
    private val fullBitmapCache: MutableMap<String, ImageBitmap> =
        Collections.synchronizedMap(
            object : LinkedHashMap<String, ImageBitmap>(MAX_FULL_BITMAP_CACHE, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean =
                    size > MAX_FULL_BITMAP_CACHE
            },
        )

    fun isImageFile(file: File): Boolean {
        val ext = file.extension.lowercase(Locale.ROOT)
        return ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
    }

    fun isVideoFile(file: File): Boolean {
        val ext = file.extension.lowercase(Locale.ROOT)
        return ext in setOf("mp4", "mov", "mkv", "avi", "webm")
    }

    fun guessMimeType(fileName: String): String =
        when (fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "bmp" -> "image/bmp"
            "pdf" -> "application/pdf"
            "mp4" -> "video/mp4"
            "mov" -> "video/quicktime"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "m4a" -> "audio/mp4"
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "ogg" -> "audio/ogg"
            "txt" -> "text/plain"
            "zip" -> "application/zip"
            else -> "application/octet-stream"
        }

    fun buildPhotoPayload(
        file: File,
        mediaId: String,
    ): ChatRichPayload {
        val img = runCatching { ImageIO.read(file) }.getOrNull()
        val skiaDims =
            if (img == null) {
                runCatching {
                    val bytes = file.readBytes()
                    SkiaImage.makeFromEncoded(bytes).use { sk -> sk.width to sk.height }
                }.getOrNull()
            } else {
                null
            }
        val width = img?.width ?: skiaDims?.first ?: 0
        val height = img?.height ?: skiaDims?.second ?: 0
        val thumbBase64 = img?.let { encodeThumbnailBase64(it) }.orEmpty()
        return ChatRichPayload(
            mediaId = mediaId,
            fileName = file.name,
            mimeType = guessMimeType(file.name),
            width = width,
            height = height,
            sizeBytes = file.length(),
            thumbnailBase64 = thumbBase64,
            transferStatus = ChatTransferState.COMPLETED,
        )
    }

    /**
     * Stages a photo into [targetFile] with WhatsApp-like standard compression (max 1440px JPEG
     * targeting inline transfer limits for instant multi-photo uploads). Animated GIFs/WebPs or
     * [preserveOriginal] == true are copied untouched.
     */
    fun stageAndBuildPhotoPayload(
        sourceFile: File,
        targetFile: File,
        mediaId: String,
        preserveOriginal: Boolean,
    ): ChatRichPayload {
        val ext = sourceFile.extension.lowercase(Locale.ROOT)
        val shouldKeepRaw = preserveOriginal || ext == "gif" || ext == "webp"
        if (!shouldKeepRaw) {
            val compressed = runCatching { compressToJpegFile(sourceFile, targetFile, maxDimPx = 1440) }.getOrNull()
            if (compressed != null) {
                val (w, h, thumb) = compressed
                val outName =
                    sourceFile.name.substringBeforeLast('.').ifBlank { "photo" } + ".jpg"
                return ChatRichPayload(
                    mediaId = mediaId,
                    fileName = outName,
                    mimeType = "image/jpeg",
                    width = w,
                    height = h,
                    sizeBytes = targetFile.length(),
                    thumbnailBase64 = thumb,
                    transferStatus = ChatTransferState.UPLOADING,
                )
            }
        }
        sourceFile.copyTo(targetFile, overwrite = true)
        return buildPhotoPayload(targetFile, mediaId).copy(
            fileName = sourceFile.name,
            transferStatus = ChatTransferState.UPLOADING,
        )
    }

    private fun readSubsampledBufferedImage(
        file: File,
        maxDimPx: Int,
    ): BufferedImage? =
        runCatching {
            ImageIO.createImageInputStream(file)?.use { iis ->
                val readers = ImageIO.getImageReaders(iis)
                if (!readers.hasNext()) return@use null
                val reader = readers.next()
                try {
                    reader.input = iis
                    val w = reader.getWidth(0).coerceAtLeast(1)
                    val h = reader.getHeight(0).coerceAtLeast(1)
                    val maxSide = maxOf(w, h)
                    var step = 1
                    while (maxSide / step > maxDimPx * 2) {
                        step *= 2
                    }
                    val param = reader.defaultReadParam
                    if (step > 1) {
                        param.setSourceSubsampling(step, step, 0, 0)
                    }
                    reader.read(0, param)
                } finally {
                    reader.dispose()
                }
            }
        }.getOrNull()

    private fun compressToJpegFile(
        sourceFile: File,
        targetFile: File,
        maxDimPx: Int,
    ): Triple<Int, Int, String>? {
        val src = readSubsampledBufferedImage(sourceFile, maxDimPx) ?: return null
        val maxSide = maxOf(src.width, src.height).coerceAtLeast(1)
        val scale = if (maxSide > maxDimPx) maxDimPx.toFloat() / maxSide.toFloat() else 1f
        val tw = (src.width * scale).toInt().coerceAtLeast(1)
        val th = (src.height * scale).toInt().coerceAtLeast(1)
        val rgb = BufferedImage(tw, th, BufferedImage.TYPE_INT_RGB)
        val g = rgb.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g.color = java.awt.Color.WHITE
            g.fillRect(0, 0, tw, th)
            g.drawImage(src, 0, 0, tw, th, null)
        } finally {
            g.dispose()
        }
        val writer = ImageIO.getImageWritersByFormatName("jpeg").asSequence().firstOrNull() ?: return null
        var bestBytes: ByteArray? = null
        try {
            for (quality in floatArrayOf(0.82f, 0.72f, 0.60f, 0.48f)) {
                val out = ByteArrayOutputStream()
                val param = writer.defaultWriteParam
                if (param.canWriteCompressed()) {
                    param.compressionMode = ImageWriteParam.MODE_EXPLICIT
                    param.compressionQuality = quality
                }
                MemoryCacheImageOutputStream(out).use { ios ->
                    writer.output = ios
                    writer.write(null, IIOImage(rgb, null, null), param)
                }
                val bytes = out.toByteArray()
                bestBytes = bytes
                if (bytes.size <= dev.zophop.data.ChatRichLimits.MAX_AUDIO_ATTACHMENT_BYTES) break
            }
        } finally {
            writer.dispose()
        }
        val finalBytes = bestBytes ?: return null
        targetFile.parentFile?.mkdirs()
        targetFile.writeBytes(finalBytes)
        return Triple(tw, th, encodeThumbnailBase64(rgb))
    }

    fun loadFilePreviewBitmap(
        file: File,
        maxDimPx: Int = 1280,
    ): ImageBitmap? {
        if (!file.exists() || !file.isFile) return null
        val key = "file_preview|${file.absolutePath}|${file.lastModified()}|$maxDimPx"
        bitmapCache[key]?.let { return it }
        val decoded = decodeDownsampledBitmap(file, maxDimPx) ?: return null
        bitmapCache[key] = decoded
        return decoded
    }

    private fun encodeThumbnailBase64(src: BufferedImage): String =
        runCatching {
            val scale = (MAX_THUMBNAIL_DIM_PX.toFloat() / maxOf(src.width, src.height).coerceAtLeast(1)).coerceAtMost(1f)
            val tw = (src.width * scale).toInt().coerceAtLeast(1)
            val th = (src.height * scale).toInt().coerceAtLeast(1)
            val thumb = BufferedImage(tw, th, BufferedImage.TYPE_INT_RGB)
            val g = thumb.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g.drawImage(src, 0, 0, tw, th, null)
            g.dispose()
            val out = ByteArrayOutputStream()
            ImageIO.write(thumb, "jpg", out)
            Base64.getEncoder().encodeToString(out.toByteArray())
        }.getOrDefault("")

    private const val MAX_PREVIEW_DIM_PX = 640
    private const val MAX_FULL_VIEWER_DIM_PX = 2560

    fun getCachedPayloadBitmap(
        payload: ChatRichPayload,
        preferFull: Boolean = false,
    ): ImageBitmap? {
        if (payload.mediaId.isBlank()) return null
        val cache = if (preferFull) fullBitmapCache else bitmapCache
        return cache[payload.mediaId]
    }

    private fun decodeDownsampledBitmap(
        file: File,
        maxDimPx: Int,
    ): ImageBitmap? =
        runCatching {
            val src = readSubsampledBufferedImage(file, maxDimPx)
            if (src != null) {
                val maxSide = maxOf(src.width, src.height)
                if (maxSide <= maxDimPx) {
                    src.toComposeImageBitmap()
                } else {
                    val scale = maxDimPx.toFloat() / maxSide.toFloat()
                    val tw = (src.width * scale).toInt().coerceAtLeast(1)
                    val th = (src.height * scale).toInt().coerceAtLeast(1)
                    val scaled = BufferedImage(tw, th, if (src.colorModel.hasAlpha()) BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB)
                    val g = scaled.createGraphics()
                    try {
                        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                        g.drawImage(src, 0, 0, tw, th, null)
                    } finally {
                        g.dispose()
                    }
                    scaled.toComposeImageBitmap()
                }
            } else {
                // Fallback to Skia for formats JDK ImageIO cannot decode (e.g., WebP, AVIF, CMYK/non-standard JPEGs).
                val bytes = file.readBytes()
                SkiaImage.makeFromEncoded(bytes).use { sk -> sk.toComposeImageBitmap() }
            }
        }.getOrNull()

    fun loadPayloadBitmap(
        container: DesktopAppContainer,
        payload: ChatRichPayload,
        preferFull: Boolean = false,
    ): ImageBitmap? {
        val cache = if (preferFull) fullBitmapCache else bitmapCache
        if (payload.mediaId.isNotBlank()) {
            cache[payload.mediaId]?.let { return it }
        }
        val fromThumb: () -> ImageBitmap? = {
            payload.thumbnailBase64.takeIf { it.isNotBlank() }?.let { b64 ->
                runCatching {
                    val bytes = Base64.getDecoder().decode(b64)
                    ImageIO.read(ByteArrayInputStream(bytes))?.toComposeImageBitmap()
                        ?: SkiaImage.makeFromEncoded(bytes).use { sk -> sk.toComposeImageBitmap() }
                }.getOrNull()
            }
        }
        val fromFile: () -> ImageBitmap? = {
            container.resolveMediaFile(payload.mediaId, payload.fileName)?.let { file ->
                if (preferFull) {
                    decodeDownsampledBitmap(file, MAX_FULL_VIEWER_DIM_PX)
                } else {
                    decodeDownsampledBitmap(file, MAX_PREVIEW_DIM_PX)
                }
            }
        }
        val resolved =
            if (preferFull) {
                fromFile() ?: fromThumb()
            } else {
                fromThumb() ?: fromFile()
            }
        if (resolved != null && payload.mediaId.isNotBlank()) {
            cache[payload.mediaId] = resolved
        }
        return resolved
    }

    fun loadMapTile(
        latitude: Double,
        longitude: Double,
        zoom: Int = 14,
    ): ImageBitmap? =
        runCatching {
            val n = 2.0.pow(zoom.toDouble())
            val x = ((longitude + 180.0) / 360.0 * n).toInt().coerceIn(0, n.toInt() - 1)
            val latRad = latitude * PI / 180.0
            val y = ((1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n).toInt().coerceIn(0, n.toInt() - 1)
            val url = URI("https://tile.openstreetmap.org/$zoom/$x/$y.png").toURL()
            val conn =
                url.openConnection().apply {
                    connectTimeout = 4000
                    readTimeout = 4000
                    setRequestProperty("User-Agent", "ZopHopDesktop/1.0")
                }
            conn.getInputStream().use { stream ->
                ImageIO.read(stream)?.toComposeImageBitmap()
            }
        }.getOrNull()

    fun openExternalFile(
        container: DesktopAppContainer,
        payload: ChatRichPayload,
    ): Boolean =
        runCatching {
            val file = container.resolveMediaFile(payload.mediaId, payload.fileName) ?: return false
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                Desktop.getDesktop().open(file)
                true
            } else {
                false
            }
        }.getOrDefault(false)

    fun openUrl(url: String): Boolean =
        runCatching {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI(url))
                true
            } else {
                false
            }
        }.getOrDefault(false)

    fun openLocationInMaps(payload: ChatRichPayload) {
        val label =
            if (payload.label.isNotBlank()) {
                URLEncoder.encode(payload.label, StandardCharsets.UTF_8)
            } else {
                ""
            }
        val url =
            if (label.isNotBlank()) {
                "https://www.openstreetmap.org/?mlat=${payload.latitude}&mlon=${payload.longitude}#map=16/${payload.latitude}/${payload.longitude}"
            } else {
                "https://www.google.com/maps?q=${payload.latitude},${payload.longitude}"
            }
        openUrl(url)
    }

    fun saveContactVcf(payload: ChatRichPayload): Boolean =
        runCatching {
            val name = payload.displayName.ifBlank { "contact" }.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val dialog = FileDialog(null as Frame?, "Save Contact", FileDialog.SAVE)
            dialog.file = "$name.vcf"
            dialog.isVisible = true
            val file = dialog.file ?: return false
            val dir = dialog.directory ?: return false
            val content =
                payload.vcard.ifBlank {
                    buildString {
                        appendLine("BEGIN:VCARD")
                        appendLine("VERSION:3.0")
                        appendLine("FN:${payload.displayName.ifBlank { "Contact" }}")
                        if (payload.organization.isNotBlank()) appendLine("ORG:${payload.organization}")
                        payload.phones.forEach { appendLine("TEL:${it.value}") }
                        payload.emails.forEach { appendLine("EMAIL:${it.value}") }
                        appendLine("END:VCARD")
                    }
                }
            File(dir, file).writeText(content)
            true
        }.getOrDefault(false)

    fun saveMediaAs(
        container: DesktopAppContainer,
        payload: ChatRichPayload,
    ): Boolean =
        runCatching {
            val src = container.resolveMediaFile(payload.mediaId, payload.fileName) ?: return false
            val dialog = FileDialog(null as Frame?, "Save File As", FileDialog.SAVE)
            dialog.file = payload.fileName.ifBlank { src.name }
            dialog.isVisible = true
            val file = dialog.file ?: return false
            val dir = dialog.directory ?: return false
            src.copyTo(File(dir, file), overwrite = true)
            true
        }.getOrDefault(false)
}

@Composable
internal fun DesktopUnreadDividerBanner(
    palette: DesktopChatPalette,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 26.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = palette.accent.copy(alpha = 0.35f),
            thickness = 1.dp,
        )
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = palette.composerFieldBg,
            border = BorderStroke(0.8.dp, palette.accent.copy(alpha = 0.45f)),
            shadowElevation = 1.dp,
        ) {
            Text(
                text = "UNREAD MESSAGES",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = palette.accent,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = palette.accent.copy(alpha = 0.35f),
            thickness = 1.dp,
        )
    }
}

@Composable
internal fun DesktopBubbleReplyQuote(
    sender: String,
    preview: String,
    accentColor: Color,
    bubbleColor: Color,
    textColor: Color,
    metaColor: Color,
    isDark: Boolean,
    isDeletedQuote: Boolean = false,
    onClick: () -> Unit,
) {
    val quoteBg = lerp(bubbleColor, MaterialTheme.colorScheme.surface, if (isDark) 0.25f else 0.55f)
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = quoteBg,
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        ) {
            Box(
                modifier = Modifier.width(3.5.dp).fillMaxHeight().background(accentColor),
            )
            Column(
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 5.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Text(
                    text = sender.ifBlank { "Message" },
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = accentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text =
                        if (isDeletedQuote) {
                            preview.ifBlank { "Original message" }
                        } else {
                            ChatMarkdownParser.stripToPlainPreview(preview).ifBlank { "Original message" }
                        },
                    style = MaterialTheme.typography.bodySmall,
                    fontSize = 12.sp,
                    fontStyle = if (isDeletedQuote) FontStyle.Italic else FontStyle.Normal,
                    color = metaColor.takeIf { it != Color.Unspecified } ?: textColor.copy(alpha = 0.78f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun DesktopDeletedBubbleContent(
    isOutgoing: Boolean,
    metaColor: Color,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(vertical = 1.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.Block,
            contentDescription = null,
            tint = metaColor,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = ChatRichContentFormatter.formatDeletedLabel(isOutgoing),
            style = MaterialTheme.typography.bodyMedium,
            fontStyle = FontStyle.Italic,
            color = metaColor,
        )
    }
}

private val WORKFLOW_PRIMARY_MESSAGE_KEYS = listOf("message", "body", "text", "content", "msg")

internal fun formatDesktopWorkflowBody(rawBody: String): String {
    val trimmed = rawBody.trim()
    if (trimmed.isEmpty()) return rawBody

    val decoded = ChatRichContentCodec.decodeWireBody(trimmed)
    if (decoded is DecodedChatWire.Message && decoded.body != trimmed) {
        val payloadJson = ChatRichContentCodec.encodePayload(decoded.payload)
        val preview = ChatRichContentFormatter.formatPreview(decoded.messageType, decoded.body, payloadJson)
        return preview.ifBlank { decoded.body }
    }

    if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return rawBody
    val jsonObj = runCatching { AppJson.parseToJsonElement(trimmed) as? JsonObject }.getOrNull() ?: return rawBody
    if (jsonObj.isEmpty()) return rawBody

    val primaryKey =
        WORKFLOW_PRIMARY_MESSAGE_KEYS.firstOrNull { key ->
            val value = jsonObj[key]
            value is JsonPrimitive && value !is JsonNull && value.content.isNotBlank()
        }

    val lines = mutableListOf<String>()
    if (primaryKey != null) {
        val primaryText = (jsonObj[primaryKey] as JsonPrimitive).content.trim()
        lines.add(primaryText)
    }

    jsonObj.entries.forEach { (key, value) ->
        if (key == primaryKey) return@forEach
        val formattedVal = formatJsonValueCompact(value)
        if (formattedVal.isNotBlank()) {
            val label =
                key
                    .replace('_', ' ')
                    .replace(Regex("([a-z])([A-Z])"), "$1 $2")
                    .split(' ')
                    .filter { it.isNotBlank() }
                    .joinToString(" ") { word -> word.replaceFirstChar { it.titlecase() } }
            lines.add("$label: $formattedVal")
        }
    }

    return if (lines.isEmpty()) rawBody else lines.joinToString("\n")
}

private fun formatJsonValueCompact(element: JsonElement): String =
    when (element) {
        is JsonNull -> ""
        is JsonPrimitive -> element.content.trim()
        is JsonArray -> element.mapNotNull { formatJsonValueCompact(it).takeIf { s -> s.isNotBlank() } }.joinToString(", ")
        is JsonObject -> element.entries.joinToString(", ") { (k, v) -> "$k=${formatJsonValueCompact(v)}" }
    }

internal fun formatDesktopMessagePreview(message: ChatMessageEntity): String =
    when {
        message.isDeleted ->
            ChatRichContentFormatter.formatDeletedLabel(message.direction == ChatDirection.OUTGOING)
        isDesktopWorkflowMessage(message) ->
            formatDesktopWorkflowBody(message.body)
        else ->
            ChatRichContentFormatter
                .formatPreview(message.messageType, message.body, message.payloadJson)
                .ifBlank { message.body }
    }

@Composable
internal fun DesktopWorkflowInnerBubble(
    message: ChatMessageEntity,
    bubbleColor: Color,
    textColor: Color,
    metaColor: Color,
    accentColor: Color,
    linkColor: Color,
    isOutgoing: Boolean,
    isDark: Boolean,
    onCopyText: ((text: String, notice: String) -> Unit)? = null,
) {
    val innerBgColor =
        if (isOutgoing) {
            lerp(bubbleColor, MaterialTheme.colorScheme.surface, if (isDark) 0.26f else 0.56f)
        } else {
            lerp(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.surface, if (isDark) 0.36f else 0.62f)
        }
    val workflowTitle = message.workflowName.ifBlank { "Workflow" }
    val rawShortId = message.executionId.ifBlank { message.workflowId }.trim().removePrefix("#")
    val workflowIdTag = if (rawShortId.isNotBlank()) "#$rawShortId" else ""
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = innerBgColor,
        border = BorderStroke(0.75.dp, accentColor.copy(alpha = if (isDark) 0.34f else 0.24f)),
        modifier = Modifier.fillMaxWidth().padding(top = 1.dp, bottom = 2.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Box(modifier = Modifier.width(3.dp).fillMaxHeight().background(accentColor))
            Column(
                modifier = Modifier.weight(1f).padding(horizontal = 9.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        workflowTitle,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = accentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (workflowIdTag.isNotBlank()) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(5.dp),
                            color = accentColor.copy(alpha = if (isDark) 0.24f else 0.12f),
                        ) {
                            Text(
                                workflowIdTag,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = accentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = accentColor.copy(alpha = if (isDark) 0.22f else 0.16f),
                )
                val displayBody = remember(message.body) { formatDesktopWorkflowBody(message.body) }
                DesktopLinkifiedText(
                    text = displayBody,
                    textColor = textColor,
                    linkColor = linkColor,
                    onCopyText = onCopyText,
                )
            }
        }
    }
}

@Composable
private fun DesktopChecklistBubbleContent(
    messageKey: String,
    rawBody: String,
    textColor: Color,
    linkColor: Color,
    highlightQuery: String,
    onCopyText: ((text: String, notice: String) -> Unit)?,
    onChecklistToggle: ((Int) -> Unit)?,
) {
    val parsedBlocks = remember(rawBody) { ChatMarkdownParser.splitChecklistBlocks(rawBody) }
    var pendingToggles by remember(messageKey) { mutableStateOf<Map<Int, Boolean>>(emptyMap()) }
    LaunchedEffect(parsedBlocks) {
        if (pendingToggles.isNotEmpty()) {
            val confirmed =
                pendingToggles.filter { (lineIdx, desired) ->
                    parsedBlocks.any { it is ChatChecklistBlock.Item && it.lineIndex == lineIdx && it.checked == desired }
                }.keys
            if (confirmed.isNotEmpty()) {
                pendingToggles = pendingToggles - confirmed
            }
        }
    }
    val blocks =
        remember(parsedBlocks, pendingToggles) {
            if (pendingToggles.isEmpty()) {
                parsedBlocks
            } else {
                parsedBlocks.map { block ->
                    if (block is ChatChecklistBlock.Item) {
                        pendingToggles[block.lineIndex]?.let { override -> block.copy(checked = override) } ?: block
                    } else {
                        block
                    }
                }
            }
        }
    val items = remember(blocks) { blocks.filterIsInstance<ChatChecklistBlock.Item>() }
    val totalCount = items.size
    val checkedCount = items.count { it.checked }
    val allDone = totalCount > 0 && checkedCount == totalCount
    val animatedProgress by animateFloatAsState(
        targetValue = if (totalCount > 0) checkedCount.toFloat() / totalCount.toFloat() else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy),
    )
    val accentDoneColor by animateColorAsState(
        targetValue = if (allDone) Color(0xFF16A34A) else linkColor,
        animationSpec = tween(durationMillis = 180),
    )
    var isExpanded by remember { mutableStateOf(false) }
    val hiddenItemCount = (totalCount - ChatMarkdownParser.DEFAULT_COLLAPSED_CHECKLIST_ITEMS).coerceAtLeast(0)
    val visibleBlocks =
        remember(blocks, isExpanded, totalCount) {
            if (isExpanded || hiddenItemCount == 0) {
                blocks
            } else {
                ChatMarkdownParser.takeChecklistBlocks(blocks, ChatMarkdownParser.DEFAULT_COLLAPSED_CHECKLIST_ITEMS)
            }
        }

    Column(
        modifier = Modifier.widthIn(min = 220.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (totalCount >= 2) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = if (allDone) Icons.Default.CheckCircle else Icons.Default.Checklist,
                            contentDescription = null,
                            tint = accentDoneColor,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = if (allDone) "All done" else "Checklist",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (allDone) accentDoneColor else textColor.copy(alpha = 0.88f),
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = accentDoneColor.copy(alpha = if (allDone) 0.16f else 0.10f),
                    ) {
                        Text(
                            text = "$checkedCount/$totalCount",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.SemiBold,
                            color = accentDoneColor,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            modifier = Modifier.widthIn(min = 40.dp).padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(textColor.copy(alpha = 0.10f)),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .fillMaxHeight()
                                .graphicsLayer {
                                    scaleX = animatedProgress.coerceIn(0f, 1f)
                                    transformOrigin = TransformOrigin(0f, 0.5f)
                                }.background(accentDoneColor),
                    )
                }
            }
            HorizontalDivider(
                thickness = 0.5.dp,
                color = textColor.copy(alpha = 0.08f),
                modifier = Modifier.padding(top = 4.dp, bottom = 3.dp),
            )
        }
        visibleBlocks.forEachIndexed { idx, block ->
            val itemKey =
                when (block) {
                    is ChatChecklistBlock.TextBlock -> "txt_$idx"
                    is ChatChecklistBlock.Item -> "item_${block.lineIndex}"
                }
            key(itemKey) {
                when (block) {
                    is ChatChecklistBlock.TextBlock ->
                        DesktopLinkifiedText(
                            text = block.text,
                            textColor = textColor,
                            linkColor = linkColor,
                            highlightQuery = highlightQuery,
                            onCopyText = onCopyText,
                        )
                    is ChatChecklistBlock.Item -> {
                        val boxFill by animateColorAsState(
                            targetValue = if (block.checked) accentDoneColor else Color.Transparent,
                            animationSpec = tween(durationMillis = 140),
                        )
                        val boxBorder by animateColorAsState(
                            targetValue = if (block.checked) accentDoneColor else linkColor.copy(alpha = 0.65f),
                            animationSpec = tween(durationMillis = 140),
                        )
                        val checkScale by animateFloatAsState(
                            targetValue = if (block.checked) 1f else 0.5f,
                            animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = Spring.DampingRatioMediumBouncy),
                        )
                        val checkAlpha by animateFloatAsState(
                            targetValue = if (block.checked) 1f else 0f,
                            animationSpec = tween(durationMillis = 110),
                        )
                        val rowBg by animateColorAsState(
                            targetValue = if (block.checked) textColor.copy(alpha = 0.045f) else Color.Transparent,
                            animationSpec = tween(durationMillis = 140),
                        )
                        val itemTextColor by animateColorAsState(
                            targetValue = if (block.checked) textColor.copy(alpha = 0.52f) else textColor,
                            animationSpec = tween(durationMillis = 140),
                        )
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 30.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(rowBg)
                                    .then(
                                        if (onChecklistToggle != null) {
                                            Modifier.clickable {
                                                pendingToggles = pendingToggles + (block.lineIndex to !block.checked)
                                                onChecklistToggle(block.lineIndex)
                                            }
                                        } else {
                                            Modifier
                                        },
                                    ).padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(5.dp),
                                color = boxFill,
                                border = BorderStroke(1.5.dp, boxBorder),
                                modifier = Modifier.size(17.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = if (block.checked) "Checked" else null,
                                        tint = Color.White,
                                        modifier =
                                            Modifier
                                                .size(12.dp)
                                                .graphicsLayer {
                                                    alpha = checkAlpha
                                                    scaleX = checkScale
                                                    scaleY = checkScale
                                                },
                                    )
                                }
                            }
                            Box(modifier = Modifier.weight(1f)) {
                                DesktopLinkifiedText(
                                    text = block.text,
                                    textColor = itemTextColor,
                                    linkColor = linkColor,
                                    highlightQuery = highlightQuery,
                                    onCopyText = onCopyText,
                                    strikethrough = block.checked,
                                    selectable = false,
                                )
                            }
                        }
                    }
                }
            }
        }
        if (hiddenItemCount > 0) {
            val label =
                when {
                    isExpanded -> "Show less"
                    hiddenItemCount == 1 -> "Show 1 more item"
                    else -> "Show $hiddenItemCount more items"
                }
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { isExpanded = !isExpanded }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = linkColor,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = linkColor,
                )
            }
        }
    }
}

@Composable
internal fun DesktopLinkifiedText(
    text: String,
    textColor: Color,
    linkColor: Color,
    highlightQuery: String = "",
    messageKey: String = "",
    onCopyText: ((text: String, notice: String) -> Unit)? = null,
    onChecklistToggle: ((Int) -> Unit)? = null,
    strikethrough: Boolean = false,
    selectable: Boolean = true,
) {
    val isChecklist = remember(text) { ChatMarkdownParser.containsChecklist(text) }
    if (isChecklist) {
        DesktopChecklistBubbleContent(
            messageKey = messageKey.ifBlank { text.hashCode().toString() },
            rawBody = text,
            textColor = textColor,
            linkColor = linkColor,
            highlightQuery = highlightQuery,
            onCopyText = onCopyText,
            onChecklistToggle = onChecklistToggle,
        )
        return
    }
    val emojiStyle = remember(text) { analyzeDesktopEmojiOnlyMessage(text) }
    val baseStyle = MaterialTheme.typography.bodyMedium
    val codeBg = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f)
    val effectiveStyle =
        remember(emojiStyle, baseStyle) {
            if (emojiStyle != null) {
                baseStyle.copy(
                    fontSize = emojiStyle.fontSizeSp.sp,
                    lineHeight = emojiStyle.lineHeightSp.sp,
                )
            } else {
                baseStyle
            }
        }
    val strikethroughStyle =
        remember(effectiveStyle) {
            effectiveStyle.copy(textDecoration = TextDecoration.LineThrough)
        }
    val hasCopyCallback = onCopyText != null
    val hasChecklistCallback = onChecklistToggle != null
    val latestOnCopyText by rememberUpdatedState(onCopyText)
    val latestOnChecklistToggle by rememberUpdatedState(onChecklistToggle)
    val isCollapsible =
        remember(text, highlightQuery) {
            highlightQuery.isBlank() && isCollapsibleDesktopMessage(text)
        }
    var isExpanded by remember(messageKey, text) { mutableStateOf(false) }
    val displayText =
        remember(text, isCollapsible, isExpanded) {
            if (!isCollapsible || isExpanded) {
                text
            } else {
                buildCollapsedDesktopPreview(text)
            }
        }
    val annotated =
        remember(displayText, linkColor, codeBg, emojiStyle, highlightQuery, hasCopyCallback, hasChecklistCallback) {
            if (emojiStyle != null || displayText.length > MAX_LINKIFY_TEXT_LENGTH) {
                buildAnnotatedString { append(if (emojiStyle != null) displayText.trim() else displayText) }
            } else {
                val parsedMd = ChatMarkdownParser.parse(displayText)
                val mdText = parsedMd.displayText
                val codeRanges = mutableListOf<IntRange>()
                buildAnnotatedString {
                    append(mdText)
                    val occupiedRanges = mutableListOf<IntRange>()

                    // 1. Markdown styles (bold, italic, strike, code, quote, list marker)
                    for (mdSpan in parsedMd.spans) {
                        val s = mdSpan.start.coerceIn(0, mdText.length)
                        val e = mdSpan.end.coerceIn(0, mdText.length)
                        if (e <= s) continue
                        val style =
                            when (mdSpan.style) {
                                ChatMarkdownStyle.BOLD -> SpanStyle(fontWeight = FontWeight.Bold)
                                ChatMarkdownStyle.ITALIC -> SpanStyle(fontStyle = FontStyle.Italic)
                                ChatMarkdownStyle.STRIKETHROUGH -> SpanStyle(textDecoration = TextDecoration.LineThrough)
                                ChatMarkdownStyle.INLINE_CODE -> {
                                    codeRanges.add(s until e)
                                    occupiedRanges.add(s until e)
                                    SpanStyle(
                                        fontFamily = FontFamily.Monospace,
                                        background = codeBg,
                                        fontSize = 12.5.sp,
                                    )
                                }
                                ChatMarkdownStyle.CODE_BLOCK -> {
                                    codeRanges.add(s until e)
                                    occupiedRanges.add(s until e)
                                    SpanStyle(
                                        fontFamily = FontFamily.Monospace,
                                        background = codeBg,
                                        fontSize = 12.sp,
                                    )
                                }
                                ChatMarkdownStyle.QUOTE -> SpanStyle(fontStyle = FontStyle.Italic)
                                ChatMarkdownStyle.LIST_MARKER ->
                                    SpanStyle(
                                        color = linkColor,
                                        fontWeight = FontWeight.Bold,
                                    )
                                ChatMarkdownStyle.CHECKLIST_UNCHECKED ->
                                    SpanStyle(
                                        color = linkColor,
                                        fontWeight = FontWeight.Bold,
                                    )
                                ChatMarkdownStyle.CHECKLIST_CHECKED ->
                                    SpanStyle(
                                        color = linkColor.copy(alpha = 0.85f),
                                        fontWeight = FontWeight.Bold,
                                    )
                                ChatMarkdownStyle.CHECKLIST_TEXT_CHECKED ->
                                    SpanStyle(
                                        textDecoration = TextDecoration.LineThrough,
                                        color = textColor.copy(alpha = 0.58f),
                                    )
                            }
                        addStyle(style, start = s, end = e)
                        val isChecklistMarker =
                            mdSpan.style == ChatMarkdownStyle.CHECKLIST_UNCHECKED ||
                                mdSpan.style == ChatMarkdownStyle.CHECKLIST_CHECKED
                        if (isChecklistMarker && mdSpan.checklistLineIndex >= 0 && hasChecklistCallback) {
                            val targetLine = mdSpan.checklistLineIndex
                            addLink(
                                clickable =
                                    LinkAnnotation.Clickable(
                                        tag = "checklist_toggle:$targetLine",
                                        linkInteractionListener = { latestOnChecklistToggle?.invoke(targetLine) },
                                    ),
                                start = s,
                                end = e,
                            )
                        }
                    }

                    fun mapRange(rawStart: Int, rawEnd: Int): IntRange {
                        val s = parsedMd.origToDisplay[rawStart.coerceIn(0, displayText.length)]
                        val e = parsedMd.origToDisplay[rawEnd.coerceIn(0, displayText.length)]
                        return s until e
                    }

                    // 2. HTTP/HTTPS URLs (trailing punctuation cleaned cleanly)
                    DesktopContextualActionEngine.extractUrls(displayText).forEach { span ->
                        val r = mapRange(span.start, span.end)
                        if (r.first <= r.last && occupiedRanges.none { r.first <= it.last && r.last >= it.first }) {
                            addLink(
                                LinkAnnotation.Url(
                                    url = span.url,
                                    styles =
                                        TextLinkStyles(
                                            style =
                                                SpanStyle(
                                                    color = linkColor,
                                                    textDecoration = TextDecoration.Underline,
                                                ),
                                        ),
                                ),
                                start = r.first,
                                end = r.last + 1,
                            )
                            occupiedRanges.add(r)
                        }
                    }

                    // 3. Email addresses (mailto: with clipboard fallback)
                    if (displayText.contains('@')) {
                        DesktopContextualActionEngine.EMAIL_REGEX.findAll(displayText).take(MAX_LINKIFY_MATCHES_PER_TYPE).forEach { match ->
                            val r = mapRange(match.range.first, match.range.last + 1)
                            if (r.first <= r.last && occupiedRanges.none { r.first <= it.last && r.last >= it.first }) {
                                val email = match.value
                                addLink(
                                    LinkAnnotation.Clickable(
                                        tag = "email",
                                        styles =
                                            TextLinkStyles(
                                                style =
                                                    SpanStyle(
                                                        color = linkColor,
                                                        textDecoration = TextDecoration.Underline,
                                                    ),
                                            ),
                                        linkInteractionListener = {
                                            if (!openDesktopMailTo(email)) {
                                                latestOnCopyText?.invoke(email, "Email copied: $email")
                                            }
                                        },
                                    ),
                                    start = r.first,
                                    end = r.last + 1,
                                )
                                occupiedRanges.add(r)
                            }
                        }
                    }

                    // 4. Phone numbers (click copies to clipboard)
                    if (DesktopContextualActionEngine.hasPhoneCandidateDigits(displayText)) {
                        DesktopContextualActionEngine.PHONE_REGEX.findAll(displayText).take(MAX_LINKIFY_MATCHES_PER_TYPE).forEach { match ->
                            val r = mapRange(match.range.first, match.range.last + 1)
                            val phone = match.value.trim()
                            if (r.first <= r.last &&
                                DesktopContextualActionEngine.isValidPhoneCandidate(phone) &&
                                occupiedRanges.none { r.first <= it.last && r.last >= it.first }
                            ) {
                                addLink(
                                    LinkAnnotation.Clickable(
                                        tag = "phone",
                                        styles =
                                            TextLinkStyles(
                                                style =
                                                    SpanStyle(
                                                        color = linkColor,
                                                        textDecoration = TextDecoration.Underline,
                                                    ),
                                            ),
                                        linkInteractionListener = {
                                            latestOnCopyText?.invoke(phone, "Phone copied: $phone")
                                        },
                                    ),
                                    start = r.first,
                                    end = r.last + 1,
                                )
                                occupiedRanges.add(r)
                            }
                        }
                    }

                    // 5. In-chat search match highlighting
                    val trimmedQuery = highlightQuery.trim()
                    if (trimmedQuery.isNotEmpty()) {
                        val lowerText = mdText.lowercase()
                        val lowerQuery = trimmedQuery.lowercase()
                        var startIdx = 0
                        while (startIdx < lowerText.length) {
                            val matchIdx = lowerText.indexOf(lowerQuery, startIdx)
                            if (matchIdx < 0) break
                            addStyle(
                                SpanStyle(
                                    background = Color(0xFFFBBF24).copy(alpha = 0.45f),
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                start = matchIdx,
                                end = matchIdx + lowerQuery.length,
                            )
                            startIdx = matchIdx + lowerQuery.length
                        }
                    }
                }
            }
        }
    val renderedStyle = if (strikethrough) strikethroughStyle else effectiveStyle
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (selectable) {
            SelectionContainer {
                Text(
                    text = annotated,
                    style = renderedStyle,
                    color = textColor,
                )
            }
        } else {
            Text(
                text = annotated,
                style = renderedStyle,
                color = textColor,
            )
        }
        if (isCollapsible) {
            Text(
                text = if (isExpanded) "Show less" else "Read more",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = linkColor,
                modifier =
                    Modifier
                        .clickable { isExpanded = !isExpanded }
                        .padding(top = 2.dp),
            )
        }
    }
}

private fun isCollapsibleDesktopMessage(text: String): Boolean {
    if (text.length > COLLAPSED_MESSAGE_MAX_CHARS) return true
    var lineBreaks = 0
    for (i in text.indices) {
        if (text[i] == '\n') {
            lineBreaks++
            if (lineBreaks >= COLLAPSED_MESSAGE_MAX_LINES) return true
        }
    }
    return false
}

private fun buildCollapsedDesktopPreview(text: String): String {
    var lineBreaks = 0
    var cutIdx = minOf(text.length, COLLAPSED_MESSAGE_PREVIEW_CHARS)
    for (i in 0 until cutIdx) {
        if (text[i] == '\n') {
            lineBreaks++
            if (lineBreaks >= COLLAPSED_MESSAGE_MAX_LINES) {
                cutIdx = i
                break
            }
        }
    }
    return text.substring(0, cutIdx).trimEnd() + "…"
}

@Composable
private fun DesktopRestrictedBubblePlaceholder(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    textColor: Color,
    metaColor: Color,
) {
    Row(
        modifier =
            Modifier
                .widthIn(min = 210.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(textColor.copy(alpha = 0.05f))
                .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = metaColor,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = metaColor,
        )
    }
}

@Suppress("LongParameterList")
@Composable
internal fun DesktopRichBubbleContent(
    container: DesktopAppContainer,
    message: ChatMessageEntity,
    payload: ChatRichPayload,
    palette: DesktopChatPalette,
    isOutgoing: Boolean,
    isDark: Boolean,
    onOpenPhotoViewer: () -> Unit,
    onOpenVideoPlayer: (() -> Unit)? = null,
    onCallBack: (isVideo: Boolean) -> Unit,
    onNotice: (String) -> Unit,
    liveSession: DesktopLiveLocationSession? = null,
    markerTitle: String = if (isOutgoing) "You" else "",
    markerAvatarUri: String = "",
    onOpenLocationMap: (() -> Unit)? = null,
    onStopLiveSharing: (() -> Unit)? = null,
    canSyncMedia: Boolean = true,
    canViewLocation: Boolean = true,
) {
    val textColor = if (isOutgoing) palette.outgoingText else palette.incomingText
    val metaColor = if (isOutgoing) palette.outgoingMeta else palette.incomingMeta
    val linkColor = if (isOutgoing) palette.outgoingLink else palette.incomingLink
    val accentColor = palette.accent
    val upperType = message.messageType.uppercase(Locale.ROOT)
    val isMediaType =
        upperType == ChatMessageType.PHOTO ||
            upperType == ChatMessageType.VIDEO ||
            upperType == ChatMessageType.FILE ||
            upperType == ChatMessageType.AUDIO

    if (!canSyncMedia && isMediaType) {
        DesktopRestrictedBubblePlaceholder(
            icon =
                when (upperType) {
                    ChatMessageType.PHOTO -> Icons.Default.PhotoLibrary
                    ChatMessageType.VIDEO -> Icons.Default.Videocam
                    else -> Icons.AutoMirrored.Filled.InsertDriveFile
                },
            label = "Media sync disabled on linked phone",
            textColor = textColor,
            metaColor = metaColor,
        )
        return
    }
    if (!canViewLocation && upperType == ChatMessageType.LOCATION) {
        DesktopRestrictedBubblePlaceholder(
            icon = Icons.Default.LocationOn,
            label = "Location viewing disabled on linked phone",
            textColor = textColor,
            metaColor = metaColor,
        )
        return
    }

    when (upperType) {
        ChatMessageType.PHOTO ->
            DesktopPhotoBubbleContent(
                container = container,
                message = message,
                payload = payload,
                caption = message.body,
                textColor = textColor,
                metaColor = metaColor,
                linkColor = linkColor,
                onOpenViewer = onOpenPhotoViewer,
            )
        ChatMessageType.VIDEO ->
            DesktopVideoBubbleContent(
                container = container,
                message = message,
                payload = payload,
                caption = message.body,
                textColor = textColor,
                metaColor = metaColor,
                linkColor = linkColor,
                onOpenVideo = {
                    if (onOpenVideoPlayer != null) {
                        onOpenVideoPlayer()
                    } else if (!DesktopMediaHelper.openExternalFile(container, payload)) {
                        onNotice("Video file not available locally")
                    }
                },
            )
        ChatMessageType.FILE ->
            DesktopFileBubbleContent(
                container = container,
                message = message,
                payload = payload,
                caption = message.body,
                textColor = textColor,
                metaColor = metaColor,
                accentColor = accentColor,
                linkColor = linkColor,
                isOutgoing = isOutgoing,
                isDark = isDark,
                onOpenFile = {
                    if (!DesktopMediaHelper.openExternalFile(container, payload)) {
                        onNotice("File not available locally")
                    }
                },
            )
        ChatMessageType.AUDIO ->
            DesktopAudioBubbleContent(
                container = container,
                message = message,
                payload = payload,
                textColor = textColor,
                metaColor = metaColor,
                accentColor = accentColor,
                isOutgoing = isOutgoing,
                isDark = isDark,
                onNotice = onNotice,
            )
        ChatMessageType.CONTACT ->
            DesktopContactBubbleContent(
                payload = payload,
                textColor = textColor,
                metaColor = metaColor,
                accentColor = accentColor,
                isOutgoing = isOutgoing,
                isDark = isDark,
                onSaveContact = {
                    if (DesktopMediaHelper.saveContactVcf(payload)) {
                        onNotice("Contact saved")
                    }
                },
            )
        ChatMessageType.LOCATION ->
            DesktopLocationBubbleContent(
                payload = payload,
                caption = message.body,
                textColor = textColor,
                metaColor = metaColor,
                accentColor = accentColor,
                linkColor = linkColor,
                isOutgoing = isOutgoing,
                isDark = isDark,
                liveSession = liveSession,
                markerTitle = markerTitle,
                markerAvatarUri = markerAvatarUri,
                onStopLiveSharing = onStopLiveSharing,
                onOpenMaps = {
                    if (onOpenLocationMap != null) {
                        onOpenLocationMap()
                    } else {
                        DesktopMediaHelper.openLocationInMaps(payload)
                    }
                },
            )
        ChatMessageType.CALL ->
            DesktopCallBubbleContent(
                payload = payload,
                fallbackBody = message.body,
                textColor = textColor,
                metaColor = metaColor,
                accentColor = accentColor,
                isOutgoing = isOutgoing,
                isDark = isDark,
                onCallBack = onCallBack,
            )
        else -> DesktopLinkifiedText(text = message.body, textColor = textColor, linkColor = linkColor)
    }
}

@Composable
private fun DesktopPhotoBubbleContent(
    container: DesktopAppContainer,
    message: ChatMessageEntity,
    payload: ChatRichPayload,
    caption: String,
    textColor: Color,
    metaColor: Color,
    linkColor: Color,
    onOpenViewer: () -> Unit,
) {
    val hasLocalFile =
        remember(payload.mediaId, payload.fileName, payload.transferStatus) {
            payload.mediaId.isNotBlank() && container.resolveMediaFile(payload.mediaId, payload.fileName)?.exists() == true
        }
    val canDownloadInP2p =
        !container.isCompanionMode &&
            !hasLocalFile &&
            payload.blobId.isNotBlank() &&
            payload.blobEncryptionKey.isNotBlank()
    val hasThumb = payload.thumbnailBase64.isNotEmpty()
    val cachedBitmap = remember(payload.mediaId) { DesktopMediaHelper.getCachedPayloadBitmap(payload) }
    val bitmap by
        produceState<ImageBitmap?>(initialValue = cachedBitmap, key1 = payload.mediaId, key2 = hasThumb, key3 = hasLocalFile) {
            if (value == null || hasLocalFile) {
                value = withContext(Dispatchers.IO) { DesktopMediaHelper.loadPayloadBitmap(container, payload) }
            }
        }
    val aspect =
        if (payload.width > 0 && payload.height > 0) {
            (payload.width.toFloat() / payload.height.toFloat()).coerceIn(0.65f, 1.8f)
        } else {
            4f / 3f
        }
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .widthIn(min = 200.dp, max = 340.dp)
                    .aspectRatio(aspect)
                    .heightIn(max = 260.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable {
                        if (canDownloadInP2p && !ChatTransferState.isActiveTransfer(payload)) {
                            container.startBlobDownload(message)
                        } else {
                            onOpenViewer()
                        }
                    },
            contentAlignment = Alignment.Center,
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap!!,
                    contentDescription = payload.fileName.ifBlank { "Photo attachment" },
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = null, tint = metaColor, modifier = Modifier.size(32.dp))
                    Text(
                        ChatRichContentFormatter.formatByteSize(payload.sizeBytes),
                        style = MaterialTheme.typography.labelSmall,
                        color = metaColor,
                    )
                }
            }
            if (canDownloadInP2p) {
                DesktopBlobTransferOverlay(
                    payload = payload,
                    onStartOrResume = { container.startBlobDownload(message) },
                    onPause = { container.pauseBlobDownload(message) },
                    onCancel = { container.cancelBlobDownload(message) },
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                )
            } else if (ChatTransferState.isActiveTransfer(payload) || ChatTransferState.isFailed(payload)) {
                DesktopTransferBadge(
                    payload = payload,
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                )
            }
        }
        if (caption.isNotBlank()) {
            DesktopLinkifiedText(text = caption, textColor = textColor, linkColor = linkColor)
        }
    }
}

@Composable
internal fun DesktopPhotoAlbumBubbleContent(
    container: DesktopAppContainer,
    items: List<Pair<ChatMessageEntity, ChatRichPayload>>,
    textColor: Color,
    metaColor: Color,
    linkColor: Color,
    onTileClick: (Int) -> Unit,
) {
    val captionText =
        remember(items) {
            items
                .mapNotNull { (msg, _) -> msg.body.trim().takeIf { it.isNotBlank() } }
                .distinct()
                .joinToString("\n")
        }
    Column(
        modifier = Modifier.widthIn(min = 240.dp, max = 360.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        when (items.size) {
            2 ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    DesktopAlbumPhotoTile(container, items[0].second, metaColor, { onTileClick(0) }, Modifier.weight(1f).aspectRatio(1f))
                    DesktopAlbumPhotoTile(container, items[1].second, metaColor, { onTileClick(1) }, Modifier.weight(1f).aspectRatio(1f))
                }
            3 ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    DesktopAlbumPhotoTile(container, items[0].second, metaColor, { onTileClick(0) }, Modifier.fillMaxWidth().aspectRatio(1.65f))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        DesktopAlbumPhotoTile(container, items[1].second, metaColor, { onTileClick(1) }, Modifier.weight(1f).aspectRatio(1f))
                        DesktopAlbumPhotoTile(container, items[2].second, metaColor, { onTileClick(2) }, Modifier.weight(1f).aspectRatio(1f))
                    }
                }
            else -> {
                val extraOverlay = if (items.size > 4) "+${items.size - 3}" else ""
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        DesktopAlbumPhotoTile(container, items[0].second, metaColor, { onTileClick(0) }, Modifier.weight(1f).aspectRatio(1f))
                        DesktopAlbumPhotoTile(container, items[1].second, metaColor, { onTileClick(1) }, Modifier.weight(1f).aspectRatio(1f))
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        DesktopAlbumPhotoTile(container, items[2].second, metaColor, { onTileClick(2) }, Modifier.weight(1f).aspectRatio(1f))
                        DesktopAlbumPhotoTile(
                            container = container,
                            payload = items[3].second,
                            metaColor = metaColor,
                            onClick = { onTileClick(3) },
                            overlayText = extraOverlay,
                            modifier = Modifier.weight(1f).aspectRatio(1f),
                        )
                    }
                }
            }
        }
        if (captionText.isNotBlank()) {
            DesktopLinkifiedText(text = captionText, textColor = textColor, linkColor = linkColor)
        }
    }
}

@Composable
private fun DesktopAlbumPhotoTile(
    container: DesktopAppContainer,
    payload: ChatRichPayload,
    metaColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    overlayText: String = "",
) {
    val hasThumb = payload.thumbnailBase64.isNotEmpty()
    val cachedBitmap = remember(payload.mediaId) { DesktopMediaHelper.getCachedPayloadBitmap(payload) }
    val bitmap by
        produceState<ImageBitmap?>(initialValue = cachedBitmap, key1 = payload.mediaId, key2 = hasThumb) {
            if (value == null) {
                value = withContext(Dispatchers.IO) { DesktopMediaHelper.loadPayloadBitmap(container, payload) }
            }
        }
    Box(
        modifier =
            modifier
                .clip(RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!,
                contentDescription = payload.fileName.ifBlank { "Photo" },
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(Icons.Default.PhotoLibrary, contentDescription = null, tint = metaColor, modifier = Modifier.size(24.dp))
        }
        if (overlayText.isNotBlank()) {
            Box(
                modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(overlayText, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = Color.White)
            }
        } else if (ChatTransferState.isActiveTransfer(payload) || ChatTransferState.isFailed(payload) || ChatTransferState.isPaused(payload)) {
            val isActive = ChatTransferState.isActiveTransfer(payload)
            val isFailed = ChatTransferState.isFailed(payload)
            val pct =
                if (payload.totalChunks > 0) {
                    ((payload.completedChunks * 100) / payload.totalChunks).coerceIn(0, 100)
                } else {
                    0
                }
            Box(
                modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (isActive) 0.28f else 0.42f)),
                contentAlignment = Alignment.Center,
            ) {
                if (isActive) {
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.62f),
                        modifier = Modifier.size(42.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (payload.totalChunks > 0 && pct > 0) {
                                CircularProgressIndicator(
                                    progress = { pct / 100f },
                                    color = Color.White,
                                    trackColor = Color.White.copy(alpha = 0.28f),
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(32.dp),
                                )
                                Text(
                                    text = "$pct%",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                )
                            } else if (LocalDesktopListScrolling.current) {
                                Icon(
                                    imageVector = Icons.Default.CloudUpload,
                                    contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.88f),
                                    modifier = Modifier.size(18.dp),
                                )
                            } else {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    trackColor = Color.White.copy(alpha = 0.24f),
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isFailed) Color(0xFFB91C1C).copy(alpha = 0.88f) else Color(0xFF92400E).copy(alpha = 0.88f),
                    ) {
                        Text(
                            text = if (isFailed) "Failed" else "Paused",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopVideoBubbleContent(
    container: DesktopAppContainer,
    message: ChatMessageEntity,
    payload: ChatRichPayload,
    caption: String,
    textColor: Color,
    metaColor: Color,
    linkColor: Color,
    onOpenVideo: () -> Unit,
) {
    val hasLocalFile =
        remember(payload.mediaId, payload.fileName, payload.transferStatus) {
            payload.mediaId.isNotBlank() && container.resolveMediaFile(payload.mediaId, payload.fileName)?.exists() == true
        }
    val canDownloadInP2p =
        !container.isCompanionMode &&
            !hasLocalFile &&
            payload.blobId.isNotBlank() &&
            payload.blobEncryptionKey.isNotBlank()
    val hasThumb = payload.thumbnailBase64.isNotEmpty()
    val cachedThumb = remember(payload.mediaId) { DesktopMediaHelper.getCachedPayloadBitmap(payload) }
    val thumb by
        produceState<ImageBitmap?>(initialValue = cachedThumb, key1 = payload.mediaId, key2 = hasThumb, key3 = hasLocalFile) {
            if (value == null || hasLocalFile) {
                value = withContext(Dispatchers.IO) { DesktopMediaHelper.loadPayloadBitmap(container, payload) }
            }
        }
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(
            modifier =
                Modifier
                    .widthIn(min = 240.dp, max = 340.dp)
                    .height(190.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black)
                    .clickable {
                        if (canDownloadInP2p && !ChatTransferState.isActiveTransfer(payload)) {
                            container.startBlobDownload(message)
                        } else {
                            onOpenVideo()
                        }
                    },
            contentAlignment = Alignment.Center,
        ) {
            if (thumb != null) {
                Image(bitmap = thumb!!, contentDescription = "Video thumbnail", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Icon(Icons.Default.Videocam, contentDescription = null, tint = Color.White.copy(alpha = 0.5f), modifier = Modifier.size(40.dp))
            }
            Box(
                modifier = Modifier.size(48.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.58f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (canDownloadInP2p && !ChatTransferState.isActiveTransfer(payload)) Icons.Default.Download else Icons.Default.PlayArrow,
                    contentDescription = if (canDownloadInP2p) "Download video" else "Play video",
                    tint = Color.White,
                    modifier = Modifier.size(28.dp),
                )
            }
            Row(
                modifier =
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.62f))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Videocam, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
                val label =
                    buildString {
                        if (payload.durationMs > 0L) append(ChatRichContentFormatter.formatAudioDuration(payload.durationMs))
                        if (payload.durationMs > 0L && payload.sizeBytes > 0L) append(" • ")
                        if (payload.sizeBytes > 0L) append(ChatRichContentFormatter.formatByteSize(payload.sizeBytes))
                    }.ifBlank { payload.fileName.ifBlank { "Video" } }
                Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White)
            }
            if (canDownloadInP2p) {
                DesktopBlobTransferOverlay(
                    payload = payload,
                    onStartOrResume = { container.startBlobDownload(message) },
                    onPause = { container.pauseBlobDownload(message) },
                    onCancel = { container.cancelBlobDownload(message) },
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                )
            } else if (ChatTransferState.isActiveTransfer(payload) || ChatTransferState.isFailed(payload)) {
                DesktopTransferBadge(payload = payload, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp))
            }
        }
        if (caption.isNotBlank()) {
            DesktopLinkifiedText(text = caption, textColor = textColor, linkColor = linkColor)
        } else if (thumb == null && payload.fileName.isNotBlank()) {
            Text(payload.fileName, style = MaterialTheme.typography.labelSmall, color = metaColor)
        }
    }
}

@Composable
private fun DesktopFileBubbleContent(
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
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            when {
                                isDownloading -> {
                                    IconButton(
                                        onClick = { container.pauseBlobDownload(message) },
                                        modifier = Modifier.size(30.dp),
                                    ) {
                                        Icon(Icons.Default.Pause, contentDescription = "Pause download", tint = accentColor, modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(
                                        onClick = { container.cancelBlobDownload(message) },
                                        modifier = Modifier.size(30.dp),
                                    ) {
                                        Icon(Icons.Default.Close, contentDescription = "Cancel download", tint = metaColor, modifier = Modifier.size(18.dp))
                                    }
                                }
                                isPaused -> {
                                    IconButton(
                                        onClick = { container.startBlobDownload(message) },
                                        modifier = Modifier.size(30.dp),
                                    ) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = "Resume download", tint = accentColor, modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(
                                        onClick = { container.cancelBlobDownload(message) },
                                        modifier = Modifier.size(30.dp),
                                    ) {
                                        Icon(Icons.Default.Close, contentDescription = "Cancel download", tint = metaColor, modifier = Modifier.size(18.dp))
                                    }
                                }
                                else -> {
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
                    LinearProgressIndicator(
                        progress = { (pct / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(2.dp),
                        color = accentColor,
                        trackColor = metaColor.copy(alpha = 0.22f),
                    )
                }
            }
        }
        if (caption.isNotBlank()) {
            DesktopLinkifiedText(text = caption, textColor = textColor, linkColor = linkColor)
        }
    }
}

@Composable
private fun DesktopAudioBubbleContent(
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
private fun DesktopContactBubbleContent(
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
private fun DesktopLocationBubbleContent(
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
private fun DesktopCallBubbleContent(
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
private fun DesktopBlobTransferOverlay(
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
private fun DesktopTransferBadge(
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

@Composable
internal fun DesktopMediaViewerDialog(
    container: DesktopAppContainer,
    items: List<Pair<ChatMessageEntity, ChatRichPayload>>,
    initialIndex: Int,
    onDismiss: () -> Unit,
    onNotice: (String) -> Unit,
) {
    var index by remember(items, initialIndex) { mutableStateOf(initialIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))) }
    val current = items.getOrNull(index) ?: return
    val (msg, payload) = current
    val hasThumb = payload.thumbnailBase64.isNotEmpty()
    val fullBitmap by
        produceState<ImageBitmap?>(initialValue = DesktopMediaHelper.getCachedPayloadBitmap(payload, preferFull = true), key1 = payload.mediaId, key2 = hasThumb) {
            if (value == null) {
                value = withContext(Dispatchers.IO) { DesktopMediaHelper.loadPayloadBitmap(container, payload, preferFull = true) }
            }
        }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            color = Color.Black.copy(alpha = 0.94f),
            modifier =
                Modifier
                    .fillMaxSize()
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown) {
                            when (event.key) {
                                Key.Escape -> {
                                    onDismiss()
                                    true
                                }
                                Key.DirectionLeft -> {
                                    if (index > 0) index--
                                    true
                                }
                                Key.DirectionRight -> {
                                    if (index < items.lastIndex) index++
                                    true
                                }
                                else -> false
                            }
                        } else {
                            false
                        }
                    },
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                if (fullBitmap != null) {
                    Image(
                        bitmap = fullBitmap!!,
                        contentDescription = payload.fileName,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(56.dp),
                    )
                } else {
                    Icon(
                        Icons.Default.PhotoLibrary,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.5f),
                        modifier = Modifier.align(Alignment.Center).size(64.dp),
                    )
                }
                Row(
                    modifier = Modifier.align(Alignment.TopEnd).padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(onClick = {
                        if (DesktopMediaHelper.saveMediaAs(container, payload)) {
                            onNotice("Image saved")
                        }
                    }) {
                        Icon(Icons.Default.Download, contentDescription = "Save image", tint = Color.White)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close viewer", tint = Color.White)
                    }
                }
                if (items.size > 1) {
                    Text(
                        "${index + 1} / ${items.size}",
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        modifier = Modifier.align(Alignment.TopStart).padding(22.dp),
                    )
                    if (index > 0) {
                        IconButton(
                            onClick = { index-- },
                            modifier = Modifier.align(Alignment.CenterStart).padding(16.dp).background(Color.Black.copy(alpha = 0.5f), CircleShape),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous", tint = Color.White)
                        }
                    }
                    if (index < items.lastIndex) {
                        IconButton(
                            onClick = { index++ },
                            modifier = Modifier.align(Alignment.CenterEnd).padding(16.dp).background(Color.Black.copy(alpha = 0.5f), CircleShape),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next", tint = Color.White)
                        }
                    }
                }
                if (msg.body.isNotBlank()) {
                    Text(
                        msg.body,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White,
                        modifier =
                            Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 24.dp, start = 32.dp, end = 32.dp),
                    )
                }
            }
        }
    }
}
