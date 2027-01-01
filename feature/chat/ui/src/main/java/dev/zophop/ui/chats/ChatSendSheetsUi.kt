package dev.zophop.ui.chats

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.zophop.data.ChatContactField
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatRichPayload
import dev.zophop.feature.location.map.MapLibreStyleConfig
import dev.zophop.feature.location.map.MapLibreStyleResolver
import dev.zophop.feature.location.ui.MapLibreLocationView
import dev.zophop.plugin.immich.ImmichBrandIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Base64

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatAttachmentPickerSheet(
    onPickPhoto: () -> Unit,
    @Suppress("UnusedParameter") onTakePhoto: () -> Unit,
    onRecordVideo: () -> Unit = {},
    onPickFile: () -> Unit,
    onPickContact: () -> Unit,
    onShareLocation: () -> Unit,
    onPickFromImmich: (() -> Unit)? = null,
    miniAppSources: List<dev.zophop.core.ui.miniapp.ChatAttachmentSourcePlugin> = emptyList(),
    onSelectMiniAppSource: (dev.zophop.core.ui.miniapp.ChatAttachmentSourcePlugin) -> Unit = {},
    onDismiss: () -> Unit,
) {
    val attachmentTiles: List<@Composable (Modifier) -> Unit> =
        buildList {
            add { tileMod ->
                AttachmentOptionTile(
                    icon = Icons.Default.PhotoLibrary,
                    label = "Photo",
                    tint = Color(0xFF7C3AED),
                    onClick = {
                        onDismiss()
                        onPickPhoto()
                    },
                    modifier = tileMod,
                )
            }
            add { tileMod ->
                AttachmentOptionTile(
                    icon = Icons.Default.Videocam,
                    label = "Video",
                    tint = Color(0xFFE11D48),
                    onClick = {
                        onDismiss()
                        onRecordVideo()
                    },
                    modifier = tileMod,
                )
            }
            add { tileMod ->
                AttachmentOptionTile(
                    icon = Icons.AutoMirrored.Filled.InsertDriveFile,
                    label = "File",
                    tint = Color(0xFF2563EB),
                    onClick = {
                        onDismiss()
                        onPickFile()
                    },
                    modifier = tileMod,
                )
            }
            add { tileMod ->
                AttachmentOptionTile(
                    icon = Icons.Default.Contacts,
                    label = "Contact",
                    tint = Color(0xFF0D9488),
                    onClick = {
                        onDismiss()
                        onPickContact()
                    },
                    modifier = tileMod,
                )
            }
            add { tileMod ->
                AttachmentOptionTile(
                    icon = Icons.Default.LocationOn,
                    label = "Location",
                    tint = Color(0xFF16A34A),
                    onClick = {
                        onDismiss()
                        onShareLocation()
                    },
                    modifier = tileMod,
                )
            }
            if (onPickFromImmich != null) {
                add { tileMod ->
                    ImmichAttachmentOptionTile(
                        onClick = {
                            onDismiss()
                            onPickFromImmich()
                        },
                        modifier = tileMod,
                    )
                }
            }
        }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Share to chat",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            AttachmentTileGrid(tiles = attachmentTiles, columns = 3)
            if (miniAppSources.isNotEmpty()) {
                androidx.compose.material3.HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    modifier = Modifier.padding(vertical = 2.dp),
                )
                Text(
                    text = "Apps",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                val appTiles: List<@Composable (Modifier) -> Unit> =
                    miniAppSources.map { source ->
                        { tileMod ->
                            MiniAppAttachmentOptionTile(
                                source = source,
                                onClick = {
                                    onDismiss()
                                    onSelectMiniAppSource(source)
                                },
                                modifier = tileMod,
                            )
                        }
                    }
                AttachmentTileGrid(tiles = appTiles, columns = 3)
            }
            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@Composable
private fun AttachmentTileGrid(
    tiles: List<@Composable (Modifier) -> Unit>,
    columns: Int = 3,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        tiles.chunked(columns).forEach { rowTiles ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                rowTiles.forEach { renderTile ->
                    renderTile(Modifier.weight(1f))
                }
                repeat(columns - rowTiles.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun MiniAppAttachmentOptionTile(
    source: dev.zophop.core.ui.miniapp.ChatAttachmentSourcePlugin,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by
        animateFloatAsState(
            targetValue = if (isPressed) 0.92f else 1f,
            animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
            label = "MiniAppAttachTileScale",
        )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier =
            modifier
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
                .clip(RoundedCornerShape(16.dp))
                .clickable(
                    interactionSource = interactionSource,
                    indication = androidx.compose.material3.ripple(),
                    onClick = onClick,
                )
                .padding(horizontal = 8.dp, vertical = 8.dp),
    ) {
        Box(
            modifier = Modifier.size(56.dp),
            contentAlignment = Alignment.Center,
        ) {
            source.Icon(modifier = Modifier)
        }
        Text(
            text = source.label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ImmichAttachmentOptionTile(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by
        animateFloatAsState(
            targetValue = if (isPressed) 0.92f else 1f,
            animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
            label = "ImmichAttachTileScale",
        )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier =
            modifier
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
                .clip(RoundedCornerShape(16.dp))
                .clickable(
                    interactionSource = interactionSource,
                    indication = androidx.compose.material3.ripple(),
                    onClick = onClick,
                )
                .padding(horizontal = 8.dp, vertical = 8.dp),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
            modifier = Modifier.size(56.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                ImmichBrandIcon(size = 28.dp)
            }
        }
        Text(
            text = "Immich",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AttachmentOptionTile(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by
        animateFloatAsState(
            targetValue = if (isPressed) 0.92f else 1f,
            animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
            label = "AttachTileScale",
        )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier =
            modifier
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
                .clip(RoundedCornerShape(16.dp))
                .clickable(
                    interactionSource = interactionSource,
                    indication = androidx.compose.material3.ripple(),
                    onClick = onClick,
                )
                .padding(horizontal = 8.dp, vertical = 8.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = tint.copy(alpha = 0.14f),
            border = BorderStroke(0.5.dp, tint.copy(alpha = 0.25f)),
            modifier = Modifier.size(56.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = tint,
                    modifier = Modifier.size(26.dp),
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun InlineMediaPreviewBar(
    messageType: String,
    attachment: PreparedMediaAttachment,
    onSend: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isPdf = ChatAttachmentHelper.isPdfAttachment(attachment.payload)
    val cachedPreview =
        remember(attachment.payload.mediaId, messageType, isPdf) {
            when {
                messageType == ChatMessageType.PHOTO || messageType == ChatMessageType.VIDEO ->
                    ChatMediaBitmapCache.getCached(
                        attachment.payload.mediaId,
                        ChatMediaBitmapCache.THUMB_MAX_DIM_PX,
                    )
                isPdf ->
                    ChatMediaBitmapCache.getCached(
                        attachment.payload.mediaId,
                        ChatMediaBitmapCache.THUMB_MAX_DIM_PX,
                    )
                else -> null
            }
        }
    val previewBitmap by produceState<ImageBitmap?>(
        initialValue = cachedPreview,
        key1 = attachment.payload.mediaId,
        key2 = messageType,
        key3 = isPdf,
    ) {
        if (value == null) {
            value =
                withContext(Dispatchers.IO) {
                    when {
                        messageType == ChatMessageType.PHOTO && attachment.mediaBytes.isNotEmpty() ->
                            ChatMediaBitmapCache.warmFromBytes(
                                attachment.payload.mediaId,
                                attachment.mediaBytes,
                                ChatMediaBitmapCache.THUMB_MAX_DIM_PX,
                            )
                        (messageType == ChatMessageType.PHOTO || messageType == ChatMessageType.VIDEO || isPdf) &&
                            attachment.payload.thumbnailBase64.isNotBlank() ->
                            runCatching {
                                val bytes = Base64.getDecoder().decode(attachment.payload.thumbnailBase64)
                                ChatMediaBitmapCache.decodeSampledBitmap(
                                    bytes,
                                    ChatMediaBitmapCache.THUMB_MAX_DIM_PX,
                                )
                            }.getOrNull()
                        else -> null
                    }
                }
        }
    }
    val displayName =
        attachment.payload.fileName.ifBlank {
            when (messageType) {
                ChatMessageType.PHOTO -> "Photo"
                ChatMessageType.VIDEO -> "Video"
                else -> "Attachment"
            }
        }
    val subtitle =
        buildList {
            if (attachment.payload.sizeBytes > 0L) {
                add(ChatRichContentFormatter.formatByteSize(attachment.payload.sizeBytes))
            }
            add(
                when {
                    messageType == ChatMessageType.VIDEO -> "Video ready"
                    messageType == ChatMessageType.PHOTO -> "Photo ready"
                    isPdf -> "PDF ready"
                    else -> "File ready"
                },
            )
            add("Add caption below")
        }.joinToString(" • ")

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier =
                    Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                val bmp = previewBitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = displayName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        imageVector =
                            if (messageType == ChatMessageType.VIDEO) {
                                Icons.Default.Videocam
                            } else {
                                Icons.AutoMirrored.Filled.InsertDriveFile
                            },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Button(
                onClick = onSend,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                modifier = Modifier.height(34.dp),
            ) {
                Text("Send", style = MaterialTheme.typography.labelMedium)
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Remove attachment",
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatMediaPreviewSendSheet(
    messageType: String,
    attachment: PreparedMediaAttachment,
    onSend: (caption: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var caption by remember { mutableStateOf("") }
    val isPdf = ChatAttachmentHelper.isPdfAttachment(attachment.payload)
    val cachedPreview =
        remember(attachment.payload.mediaId, messageType, isPdf) {
            when {
                messageType == ChatMessageType.PHOTO || messageType == ChatMessageType.VIDEO ->
                    ChatMediaBitmapCache.getCached(
                        attachment.payload.mediaId,
                        ChatMediaBitmapCache.BUBBLE_MAX_DIM_PX,
                    )
                isPdf ->
                    ChatMediaBitmapCache.getCached(
                        attachment.payload.mediaId,
                        ChatMediaBitmapCache.THUMB_MAX_DIM_PX,
                    )
                else -> null
            }
        }
    val previewBitmap by produceState<ImageBitmap?>(
        initialValue = cachedPreview,
        key1 = attachment.payload.mediaId,
        key2 = messageType,
        key3 = isPdf,
    ) {
        if (value == null) {
            value =
                withContext(Dispatchers.IO) {
                    when {
                        messageType == ChatMessageType.PHOTO && attachment.mediaBytes.isNotEmpty() ->
                            ChatMediaBitmapCache.warmFromBytes(
                                attachment.payload.mediaId,
                                attachment.mediaBytes,
                                ChatMediaBitmapCache.BUBBLE_MAX_DIM_PX,
                            )
                        (messageType == ChatMessageType.PHOTO || messageType == ChatMessageType.VIDEO || isPdf) &&
                            attachment.payload.thumbnailBase64.isNotBlank() ->
                            runCatching {
                                val bytes = Base64.getDecoder().decode(attachment.payload.thumbnailBase64)
                                ChatMediaBitmapCache.decodeSampledBitmap(
                                    bytes,
                                    ChatMediaBitmapCache.THUMB_MAX_DIM_PX,
                                )
                            }.getOrNull()
                        else -> null
                    }
                }
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text =
                    when {
                        messageType == ChatMessageType.PHOTO -> "Send Photo"
                        messageType == ChatMessageType.VIDEO -> "Send Video"
                        isPdf -> "Send PDF"
                        else -> "Send File"
                    },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            val resolvedPreviewBitmap = previewBitmap
            if (resolvedPreviewBitmap != null &&
                (messageType == ChatMessageType.PHOTO || messageType == ChatMessageType.VIDEO)
            ) {
                Image(
                    bitmap = resolvedPreviewBitmap,
                    contentDescription = if (messageType == ChatMessageType.VIDEO) "Video preview" else "Photo preview",
                    contentScale = ContentScale.Fit,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                )
            } else {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        if (isPdf && resolvedPreviewBitmap != null) {
                            Image(
                                bitmap = resolvedPreviewBitmap,
                                contentDescription = "PDF page 1 preview",
                                contentScale = ContentScale.Fit,
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 170.dp)
                                        .background(Color.White),
                            )
                            HorizontalDivider(thickness = 0.5.dp)
                        }
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector =
                                    if (isPdf) {
                                        Icons.Default.PictureAsPdf
                                    } else {
                                        Icons.AutoMirrored.Filled.InsertDriveFile
                                    },
                                contentDescription = null,
                                tint = if (isPdf) Color(0xFFDC2626) else MaterialTheme.colorScheme.primary,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = attachment.payload.fileName,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val meta =
                                    buildString {
                                        append(ChatRichContentFormatter.formatByteSize(attachment.payload.sizeBytes))
                                        if (isPdf && attachment.payload.pageCount > 0) {
                                            append(" • ")
                                            append(attachment.payload.pageCount)
                                            append(if (attachment.payload.pageCount == 1) " page" else " pages")
                                        }
                                    }
                                Text(
                                    text = meta,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            Text(
                text = "Compressed size: ${ChatRichContentFormatter.formatByteSize(attachment.payload.sizeBytes)} • End-to-end encrypted",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = caption,
                onValueChange = { caption = it },
                label = { Text("Add a caption (optional)") },
                maxLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Spacer(modifier = Modifier.width(8.dp))
                Button(onClick = { onSend(caption.trim()) }) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Send")
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatContactSendSheet(
    initialPayload: ChatRichPayload,
    onPickFromPhone: () -> Unit,
    onSend: (ChatRichPayload) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(initialPayload) { mutableStateOf(initialPayload.displayName) }
    var phone by remember(initialPayload) { mutableStateOf(initialPayload.phones.firstOrNull()?.value.orEmpty()) }
    var email by remember(initialPayload) { mutableStateOf(initialPayload.emails.firstOrNull()?.value.orEmpty()) }
    var org by remember(initialPayload) { mutableStateOf(initialPayload.organization) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Share Contact",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                OutlinedButton(onClick = onPickFromPhone) {
                    Text("Pick from phone")
                }
            }
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = phone,
                onValueChange = { phone = it },
                label = { Text("Phone number") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text("Email (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = org,
                onValueChange = { org = it },
                label = { Text("Organization (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            val canSend = name.isNotBlank() || phone.isNotBlank() || email.isNotBlank()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    enabled = canSend,
                    onClick = {
                        val phones =
                            buildList {
                                if (phone.isNotBlank()) add(ChatContactField("Mobile", phone.trim()))
                                addAll(initialPayload.phones.drop(1))
                            }
                        val emails =
                            buildList {
                                if (email.isNotBlank()) add(ChatContactField("Email", email.trim()))
                                addAll(initialPayload.emails.drop(1))
                            }
                        onSend(
                            ChatRichPayload(
                                displayName = name.trim().ifBlank { phone.trim().ifBlank { email.trim() } },
                                phones = phones,
                                emails = emails,
                                organization = org.trim(),
                            ),
                        )
                    },
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Send")
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Suppress("LongParameterList", "CyclomaticComplexMethod", "LongMethod")
@Composable
internal fun ChatLocationSendSheet(
    initialPayload: ChatRichPayload,
    styleConfig: MapLibreStyleConfig = MapLibreStyleConfig(MapLibreStyleResolver.DEFAULT_STYLE_URL),
    onRefreshCurrentLocation: () -> Unit,
    onSend: (ChatRichPayload, caption: String) -> Unit,
    onStartLiveLocation: ((durationMs: Long, isAlways: Boolean, isApproximate: Boolean) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    var label by remember(initialPayload) { mutableStateOf(initialPayload.label) }
    var latText by remember(initialPayload) {
        mutableStateOf(
            if (initialPayload.latitude != 0.0 || initialPayload.longitude != 0.0) {
                initialPayload.latitude.toString()
            } else {
                ""
            },
        )
    }
    var lngText by remember(initialPayload) {
        mutableStateOf(
            if (initialPayload.latitude != 0.0 || initialPayload.longitude != 0.0) {
                initialPayload.longitude.toString()
            } else {
                ""
            },
        )
    }
    var caption by remember { mutableStateOf("") }
    // 0 = one-time, 1 = 15m, 2 = 1h, 3 = 8h, 4 = Always
    var selectedDurationOption by remember { mutableStateOf(0) }
    var isApproximate by remember { mutableStateOf(false) }
    var showManualCoords by remember { mutableStateOf(false) }
    var recenterTrigger by remember { mutableStateOf(0) }

    val parsedLat = latText.trim().toDoubleOrNull()
    val parsedLng = lngText.trim().toDoubleOrNull()
    val validCoords =
        parsedLat != null &&
            parsedLng != null &&
            parsedLat in -90.0..90.0 &&
            parsedLng in -180.0..180.0 &&
            (parsedLat != 0.0 || parsedLng != 0.0)

    Dialog(
        onDismissRequest = onDismiss,
        properties =
            DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
    ) {
        Scaffold(
            modifier =
                Modifier
                    .fillMaxSize()
                    .testTag("full_screen_location_picker"),
            topBar = {
                TopAppBar(
                    modifier = Modifier.statusBarsPadding(),
                    title = {
                        Text(
                            text = "Send Location",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, contentDescription = "Close")
                        }
                    },
                    actions = {
                        IconButton(onClick = onRefreshCurrentLocation) {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh GPS")
                        }
                    },
                )
            },
            bottomBar = {
                Surface(
                    tonalElevation = 3.dp,
                    shadowElevation = 10.dp,
                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .imePadding()
                                .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (initialPayload.address.isNotBlank()) {
                            Text(
                                text = initialPayload.address,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        if (onStartLiveLocation != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val isOneTime = selectedDurationOption == 0
                                Surface(
                                    onClick = { selectedDurationOption = 0 },
                                    shape = RoundedCornerShape(12.dp),
                                    color =
                                        if (isOneTime) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                                        },
                                    border =
                                        if (isOneTime) {
                                            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                                        } else {
                                            null
                                        },
                                    modifier =
                                        Modifier
                                            .weight(1f)
                                            .testTag("location_mode_chip_0"),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Place,
                                            contentDescription = null,
                                            tint =
                                                if (isOneTime) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Column {
                                            Text(
                                                text = "Current",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            Text(
                                                text = "One-time pin",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }

                                val isLive = selectedDurationOption > 0
                                Surface(
                                    onClick = {
                                        if (selectedDurationOption == 0) selectedDurationOption = 2
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    color =
                                        if (isLive) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                                        },
                                    border =
                                        if (isLive) {
                                            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                                        } else {
                                            null
                                        },
                                    modifier =
                                        Modifier
                                            .weight(1f)
                                            .testTag("location_mode_chip_live"),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.LocationOn,
                                            contentDescription = null,
                                            tint =
                                                if (isLive) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Column {
                                            Text(
                                                text = "Live",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            Text(
                                                text = "Real-time updates",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }

                            if (selectedDurationOption > 0) {
                                Text(
                                    text = "Duration",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    listOf(
                                        1 to "15 min",
                                        2 to "1 hour",
                                        3 to "8 hours",
                                    ).forEach { (idx, labelText) ->
                                        FilterChip(
                                            selected = selectedDurationOption == idx,
                                            onClick = { selectedDurationOption = idx },
                                            label = { Text(labelText) },
                                            modifier = Modifier.testTag("location_mode_chip_$idx"),
                                        )
                                    }
                                }
                                Text(
                                    text = "Precision",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(
                                        selected = !isApproximate,
                                        onClick = { isApproximate = false },
                                        label = { Text("Exact") },
                                    )
                                    FilterChip(
                                        selected = isApproximate,
                                        onClick = { isApproximate = true },
                                        label = { Text("Approximate (~1 km)") },
                                    )
                                }
                                Text(
                                    text = "Tip: Enable Always-On sharing anytime from this contact's Profile.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        if (selectedDurationOption == 0) {
                            OutlinedTextField(
                                value = caption,
                                onValueChange = { caption = it },
                                label = { Text("Add a note (optional)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            TextButton(
                                onClick = { showManualCoords = !showManualCoords },
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                            ) {
                                Text(
                                    if (showManualCoords) "Hide manual coordinates" else "Edit label or coordinates",
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                            if (showManualCoords) {
                                OutlinedTextField(
                                    value = label,
                                    onValueChange = { label = it },
                                    label = { Text("Place label") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OutlinedTextField(
                                        value = latText,
                                        onValueChange = { latText = it },
                                        label = { Text("Latitude") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                    OutlinedTextField(
                                        value = lngText,
                                        onValueChange = { lngText = it },
                                        label = { Text("Longitude") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }

                        val ctaText =
                            when (selectedDurationOption) {
                                1 -> "Share live location (15 min)"
                                2 -> "Share live location (1 hour)"
                                3 -> "Share live location (8 hours)"
                                else -> "Send current location"
                            }
                        Button(
                            enabled = selectedDurationOption > 0 || validCoords,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .testTag("location_send_confirm_button"),
                            shape = RoundedCornerShape(12.dp),
                            onClick = {
                                when (selectedDurationOption) {
                                    1 -> onStartLiveLocation?.invoke(15 * 60_000L, false, isApproximate)
                                    2 -> onStartLiveLocation?.invoke(60 * 60_000L, false, isApproximate)
                                    3 -> onStartLiveLocation?.invoke(8 * 60 * 60_000L, false, isApproximate)
                                    else -> {
                                        if (parsedLat != null && parsedLng != null) {
                                            onSend(
                                                initialPayload.copy(
                                                    latitude = parsedLat,
                                                    longitude = parsedLng,
                                                    label = label.trim().ifBlank { "Shared Location" },
                                                ),
                                                caption.trim(),
                                            )
                                        }
                                    }
                                }
                            },
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(ctaText)
                        }
                    }
                }
            },
        ) { innerPadding ->
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                if (validCoords && parsedLat != null && parsedLng != null) {
                    MapLibreLocationView(
                        latitude = parsedLat,
                        longitude = parsedLng,
                        accuracyMeters = initialPayload.accuracyMeters,
                        styleConfig = styleConfig,
                        interactive = true,
                        followTarget = true,
                        recenterTrigger = recenterTrigger,
                        isLiveActive = selectedDurationOption > 0,
                        markerTitle = "You",
                        modifier = Modifier.fillMaxSize(),
                    )
                    FilledTonalIconButton(
                        onClick = {
                            recenterTrigger++
                            onRefreshCurrentLocation()
                        },
                        modifier =
                            Modifier
                                .align(Alignment.BottomEnd)
                                .padding(16.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.MyLocation,
                            contentDescription = "Center on current GPS",
                        )
                    }
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(24.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.LocationOn,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(44.dp),
                        )
                        Text(
                            text = "Fetching your location...",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(onClick = onRefreshCurrentLocation) {
                            Text("Use current GPS")
                        }
                    }
                }
            }
        }
    }
}
