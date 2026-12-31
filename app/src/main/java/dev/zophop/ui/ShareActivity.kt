package dev.zophop.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.pm.ShortcutManagerCompat
import dagger.hilt.android.AndroidEntryPoint
import dev.zophop.core.ui.ZopHopTheme
import dev.zophop.core.ui.components.WavyLinearProgressIndicator
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.PeerProfileImageStore
import dev.zophop.domain.engine.executors.ChatNotificationHelper
import dev.zophop.feature.chat.domain.ChatsViewModel
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.ui.chats.AttachmentPrepResult
import dev.zophop.ui.chats.ChatAttachmentHelper
import dev.zophop.ui.chats.PreparedMediaAttachment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@AndroidEntryPoint
class ShareActivity : ComponentActivity() {
    private val chatsViewModel: ChatsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val parsed = parseShareIntent(intent)
        if (parsed.uris.isEmpty() && parsed.text.isBlank()) {
            Toast.makeText(this, "No content to share", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        setContent {
            ZopHopTheme {
                ShareTargetPickerScreen(
                    uris = parsed.uris,
                    text = parsed.text,
                    isForwardAction = false,
                    forwardedMessageIds = emptyList(),
                    initialShortcutId = parsed.shortcutId,
                    chatsViewModel = chatsViewModel,
                    onDismiss = { finish() },
                    onShareComplete = { selectedTargets ->
                        if (selectedTargets.size == 1) {
                            val target = selectedTargets.first()
                            val chatIntent =
                                Intent(this, MainActivity::class.java).apply {
                                    putExtra(ChatNotificationHelper.EXTRA_OPEN_CHAT_ID, target.chatId)
                                    putExtra(ChatNotificationHelper.EXTRA_OPEN_CHAT_TITLE, target.displayName)
                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                                }
                            startActivity(chatIntent)
                        } else {
                            Toast.makeText(this, "Shared to ${selectedTargets.size} chats", Toast.LENGTH_SHORT).show()
                        }
                        finish()
                    },
                )
            }
        }
    }
}

private data class ParsedShareInput(
    val uris: List<Uri> = emptyList(),
    val text: String = "",
    val shortcutId: String = "",
)

private fun parseShareIntent(intent: Intent?): ParsedShareInput {
    val action = intent?.action
    val shortcutId = intent?.getStringExtra(ShortcutManagerCompat.EXTRA_SHORTCUT_ID).orEmpty().trim()
    val sharedUris = mutableListOf<Uri>()
    var sharedText = ""

    if (action == Intent.ACTION_SEND) {
        val streamUri =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
            }
        if (streamUri != null) {
            sharedUris.add(streamUri)
        }
        sharedText = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty().trim()
    } else if (action == Intent.ACTION_SEND_MULTIPLE) {
        val streamUris =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
            }
        if (!streamUris.isNullOrEmpty()) {
            sharedUris.addAll(streamUris.filterNotNull())
        }
        sharedText = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty().trim()
    }
    return ParsedShareInput(uris = sharedUris, text = sharedText, shortcutId = shortcutId)
}

internal data class ShareRecipientTarget(
    val peer: P2pPeerConfig,
    val chatId: String,
    val displayName: String,
    val subtitle: String,
    val isOnline: Boolean = false,
)

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("LongParameterList")
@Composable
internal fun ShareTargetPickerScreen(
    uris: List<Uri>,
    text: String,
    isForwardAction: Boolean = false,
    forwardedMessageIds: List<String> = emptyList(),
    initialShortcutId: String = "",
    chatsViewModel: ChatsViewModel,
    onDismiss: () -> Unit,
    onShareComplete: (List<ShareRecipientTarget>) -> Unit,
) {
    val connectedDevicesNullable by chatsViewModel.connectedChatDevices.collectAsState(initial = null)
    val isLoading = connectedDevicesNullable == null
    val connectedDevices = connectedDevicesNullable.orEmpty()

    val selectedTargets = remember { mutableStateListOf<ShareRecipientTarget>() }
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    var isProcessing by remember { mutableStateOf(false) }
    var prepProgress by remember { mutableStateOf<SharePrepProgress?>(null) }
    var appliedShortcutPreselect by remember { mutableStateOf(false) }

    val recipients =
        remember(connectedDevices) {
            connectedDevices.mapNotNull { device ->
                val cleanChatId = device.chatId.trim()
                if (cleanChatId.isBlank() || device.peer.peerId.isBlank()) {
                    null
                } else {
                    val usernamePrefix = device.peer.username.takeIf { it.isNotBlank() }?.let { "@$it • " }.orEmpty()
                    ShareRecipientTarget(
                        peer = device.peer,
                        chatId = cleanChatId,
                        displayName = device.displayName,
                        subtitle = "${usernamePrefix}Paired P2P Device • ${if (device.isOnline) "Online" else "Offline"}",
                        isOnline = device.isOnline,
                    )
                }
            }
        }

    LaunchedEffect(initialShortcutId, recipients) {
        if (initialShortcutId.isNotBlank() && !appliedShortcutPreselect && recipients.isNotEmpty()) {
            val matched =
                recipients.firstOrNull { target ->
                    ChatNotificationHelper.shortcutIdForChat(target.peer.peerId) == initialShortcutId ||
                        ChatNotificationHelper.shortcutIdForChat(target.chatId) == initialShortcutId
                }
            if (matched != null && matched !in selectedTargets) {
                selectedTargets.add(matched)
            }
            appliedShortcutPreselect = true
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = if (isForwardAction) "Forward to..." else "Send to...",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (selectedTargets.isNotEmpty()) {
                            Text(
                                text = "${selectedTargets.size} selected",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Close share picker")
                    }
                },
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
            )
        },
        floatingActionButton = {
            if (selectedTargets.isNotEmpty()) {
                FloatingActionButton(
                    onClick = {
                        if (isProcessing) return@FloatingActionButton
                        isProcessing = true
                        val snapshotTargets = selectedTargets.toList()
                        coroutineScope.launch {
                            val dispatched =
                                dispatchShareSelection(
                                    context = context,
                                    chatsViewModel = chatsViewModel,
                                    isForwardAction = isForwardAction,
                                    forwardedMessageIds = forwardedMessageIds,
                                    uris = uris,
                                    text = text,
                                    selectedTargets = snapshotTargets,
                                    onPrepProgress = { prepProgress = it },
                                )
                            prepProgress = null
                            if (dispatched.errorSummary.isNotBlank()) {
                                Toast.makeText(context, dispatched.errorSummary, Toast.LENGTH_LONG).show()
                            }
                            if (dispatched.sentAny) {
                                onShareComplete(snapshotTargets)
                            } else {
                                isProcessing = false
                            }
                        }
                    },
                    containerColor = Color(0xFF00A884),
                    contentColor = Color.White,
                    shape = CircleShape,
                ) {
                    if (isProcessing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            color = Color.White,
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
                    }
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.surface,
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
        ) {
            val currentPrep = prepProgress
            if (currentPrep != null) {
                SharePrepProgressBanner(currentPrep)
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
            }
            if (text.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = text.take(120),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
            }

            if (isLoading && recipients.isEmpty()) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(32.dp))
                        Text(
                            text = "Loading paired devices...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else if (recipients.isEmpty()) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Pair a P2P device in Chats to share or forward messages",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp),
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 80.dp),
                ) {
                    items(recipients, key = { it.peer.peerId }) { target ->
                        ShareRecipientRow(
                            target = target,
                            isSelected = target in selectedTargets,
                            onToggle = {
                                if (target in selectedTargets) {
                                    selectedTargets.remove(target)
                                } else {
                                    selectedTargets.add(target)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

private data class SharePrepProgress(
    val fileName: String = "Preparing shared file…",
    val copiedBytes: Long = 0L,
    val totalBytes: Long = -1L,
)

@Composable
private fun SharePrepProgressBanner(currentPrep: SharePrepProgress) {
    val hasBytes = currentPrep.copiedBytes > 0L
    val progress =
        if (hasBytes && currentPrep.totalBytes > 0L) {
            (currentPrep.copiedBytes.toFloat() / currentPrep.totalBytes.toFloat()).coerceIn(0f, 1f)
        } else {
            null
        }
    val pctText = progress?.let { "${(it * 100f).toInt().coerceIn(0, 100)}%" }
    val subtitle =
        when {
            hasBytes && currentPrep.totalBytes > 0L ->
                "${ChatRichContentFormatter.formatByteSize(currentPrep.copiedBytes)} / ${
                    ChatRichContentFormatter.formatByteSize(currentPrep.totalBytes)
                }"
            hasBytes ->
                "${ChatRichContentFormatter.formatByteSize(currentPrep.copiedBytes)} downloaded"
            currentPrep.totalBytes > 0L ->
                "Waiting for file… (${ChatRichContentFormatter.formatByteSize(currentPrep.totalBytes)})"
            else -> "Waiting for file…"
        }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = currentPrep.fileName.ifBlank { "Preparing shared file…" },
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                WavyLinearProgressIndicator(
                    progress = progress?.let { p -> { p } },
                    color = Color(0xFF00A884),
                    trackColor = Color(0xFF00A884).copy(alpha = 0.2f),
                    strokeWidth = 3.dp,
                    amplitude = 2.dp,
                    wavelength = 16.dp,
                    modifier = Modifier.weight(1f),
                )
                if (pctText != null) {
                    Text(
                        text = pctText,
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF00A884),
                        maxLines = 1,
                    )
                }
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private data class ShareDispatchOutcome(
    val sentAny: Boolean,
    val errorSummary: String = "",
)

private data class PreparedBatchResult(
    val attachments: List<PreparedMediaAttachment>,
    val failures: List<String>,
)

@Suppress("LongParameterList")
private suspend fun dispatchShareSelection(
    context: Context,
    chatsViewModel: ChatsViewModel,
    isForwardAction: Boolean,
    forwardedMessageIds: List<String>,
    uris: List<Uri>,
    text: String,
    selectedTargets: List<ShareRecipientTarget>,
    onPrepProgress: (SharePrepProgress) -> Unit = {},
): ShareDispatchOutcome {
    if (isForwardAction && forwardedMessageIds.isNotEmpty()) {
        val forwardedCount =
            chatsViewModel.forwardEligibleMessages(
                messageIds = forwardedMessageIds,
                targetChatIds = selectedTargets.map { it.peer.peerId },
            )
        return if (forwardedCount > 0) {
            ShareDispatchOutcome(sentAny = true)
        } else {
            ShareDispatchOutcome(
                sentAny = false,
                errorSummary = "Incomplete, cancelled, or failed file transfers cannot be forwarded",
            )
        }
    }

    val prep = prepareSharedAttachments(context, uris, onPrepProgress)
    val errorSummary =
        when {
            prep.failures.isEmpty() -> ""
            prep.attachments.isEmpty() && text.isBlank() -> prep.failures.first()
            else -> "${prep.failures.size} attachment(s) skipped: ${prep.failures.first()}"
        }

    if (prep.attachments.isEmpty() && text.isBlank()) {
        return ShareDispatchOutcome(sentAny = false, errorSummary = errorSummary)
    }

    selectedTargets.forEach { target ->
        prep.attachments.forEach { attachment ->
            val msgType =
                when {
                    attachment.payload.mimeType.startsWith("image/", ignoreCase = true) -> ChatMessageType.PHOTO
                    attachment.payload.mimeType.startsWith("video/", ignoreCase = true) -> ChatMessageType.VIDEO
                    else -> ChatMessageType.FILE
                }
            chatsViewModel.sendRichChatMessageToPeer(
                peer = target.peer,
                chatId = target.chatId,
                chatTitle = target.displayName,
                messageType = msgType,
                body = "",
                payload = attachment.payload,
                mediaBytes = attachment.mediaBytes,
            )
        }
        if (text.isNotBlank()) {
            chatsViewModel.sendDirectChatMessageToPeer(
                peer = target.peer,
                chatId = target.chatId,
                chatTitle = target.displayName,
                body = text,
            )
        }
    }
    return ShareDispatchOutcome(sentAny = true, errorSummary = errorSummary)
}

private suspend fun prepareSharedAttachments(
    context: Context,
    uris: List<Uri>,
    onPrepProgress: (SharePrepProgress) -> Unit = {},
): PreparedBatchResult =
    withContext(Dispatchers.IO) {
        val attachments = mutableListOf<PreparedMediaAttachment>()
        val failures = mutableListOf<String>()
        for (uri in uris) {
            var currentName = "Preparing shared file…"
            var currentTotal = -1L
            val onMeta: (String, Long) -> Unit = { name, total ->
                currentName = name.ifBlank { currentName }
                currentTotal = total
                onPrepProgress(SharePrepProgress(fileName = currentName, copiedBytes = 0L, totalBytes = currentTotal))
            }
            val onProg: (Long, Long) -> Unit = { copied, total ->
                if (total > 0L) currentTotal = total
                onPrepProgress(SharePrepProgress(fileName = currentName, copiedBytes = copied, totalBytes = currentTotal))
            }
            onPrepProgress(SharePrepProgress(fileName = currentName, copiedBytes = 0L, totalBytes = -1L))
            val mime = context.contentResolver.getType(uri).orEmpty()
            val result =
                when {
                    mime.startsWith("image/", ignoreCase = true) -> ChatAttachmentHelper.preparePhotoFromUri(context, uri)
                    mime.startsWith("video/", ignoreCase = true) ->
                        ChatAttachmentHelper.prepareVideoFromUri(
                            context = context,
                            uri = uri,
                            onMetadataReady = onMeta,
                            onProgress = onProg,
                        )
                    else ->
                        ChatAttachmentHelper.prepareFileFromUri(
                            context = context,
                            uri = uri,
                            onMetadataReady = onMeta,
                            onProgress = onProg,
                        )
                }
            when (result) {
                is AttachmentPrepResult.Success -> attachments.add(result.value)
                is AttachmentPrepResult.Failure -> failures.add(result.reason)
            }
        }
        PreparedBatchResult(attachments = attachments, failures = failures)
    }

@Composable
private fun ShareRecipientRow(
    target: ShareRecipientTarget,
    isSelected: Boolean,
    onToggle: () -> Unit,
) {
    Surface(
        onClick = onToggle,
        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.15f) else Color.Transparent,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val context = LocalContext.current
            val avatarBitmap by produceState<ImageBitmap?>(
                initialValue = null,
                target.peer.avatarUri,
                target.peer.peerId,
                target.displayName,
            ) {
                value =
                    withContext(Dispatchers.IO) {
                        val path =
                            PeerProfileImageStore.resolvePeerImagePath(
                                context = context,
                                pathOrUri = target.peer.avatarUri,
                                peerId = target.peer.peerId,
                                name = target.displayName,
                            )
                        if (path.isNotBlank()) {
                            PeerProfileImageStore.loadBitmap(context, path, maxDimPx = 128)?.asImageBitmap()
                        } else {
                            null
                        }
                    }
            }
            Box(modifier = Modifier.size(48.dp)) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    val currentAvatar = avatarBitmap
                    if (currentAvatar != null) {
                        Image(
                            bitmap = currentAvatar,
                            contentDescription = target.displayName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = target.displayName.take(2).uppercase(Locale.ROOT).ifBlank { "ZP" },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }
                if (isSelected) {
                    Surface(
                        shape = CircleShape,
                        color = Color(0xFF00A884),
                        border = BorderStroke(2.dp, MaterialTheme.colorScheme.surface),
                        modifier =
                            Modifier
                                .size(20.dp)
                                .align(Alignment.BottomEnd)
                                .offset(x = 2.dp, y = 2.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.padding(2.dp),
                        )
                    }
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = target.displayName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = target.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
