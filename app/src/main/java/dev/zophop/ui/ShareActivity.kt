package dev.zophop.ui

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
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Devices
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dagger.hilt.android.AndroidEntryPoint
import dev.zophop.core.ui.ZopHopTheme
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatThreadSummary
import dev.zophop.domain.engine.executors.ChatNotificationHelper
import dev.zophop.feature.chat.domain.ChatsViewModel
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.ui.chats.AttachmentPrepResult
import dev.zophop.ui.chats.ChatAttachmentHelper
import dev.zophop.ui.chats.ConnectedChatDevice
import dev.zophop.ui.chats.PreparedMediaAttachment
import kotlinx.coroutines.launch

@AndroidEntryPoint
class ShareActivity : ComponentActivity() {
    private val chatsViewModel: ChatsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val action = intent?.action
        val sharedUris = mutableListOf<Uri>()
        var sharedText = ""
        var isForwardAction = false
        var forwardedMessageIds = emptyList<String>()

        if (action == "dev.zophop.ACTION_FORWARD") {
            isForwardAction = true
            forwardedMessageIds = intent.getStringArrayListExtra("message_ids").orEmpty()
        } else if (action == Intent.ACTION_SEND) {
            val streamUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
            }
            if (streamUri != null) {
                sharedUris.add(streamUri)
            }
            val extraText = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty().trim()
            if (extraText.isNotBlank()) {
                sharedText = extraText
            }
        } else if (action == Intent.ACTION_SEND_MULTIPLE) {
            val streamUris = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
            }
            if (!streamUris.isNullOrEmpty()) {
                sharedUris.addAll(streamUris.filterNotNull())
            }
        }

        if (sharedUris.isEmpty() && sharedText.isBlank() && !isForwardAction) {
            Toast.makeText(this, "No content to share", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        if (isForwardAction && forwardedMessageIds.isEmpty()) {
            Toast.makeText(this, "No messages to forward", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        setContent {
            ZopHopTheme {
                ShareTargetPickerScreen(
                    uris = sharedUris,
                    text = sharedText,
                    isForwardAction = isForwardAction,
                    forwardedMessageIds = forwardedMessageIds,
                    chatsViewModel = chatsViewModel,
                    onDismiss = { finish() },
                    onShareComplete = { selectedTargets ->
                        if (selectedTargets.size == 1) {
                            val target = selectedTargets.first()
                            val chatIntent = Intent(this, MainActivity::class.java).apply {
                                putExtra(ChatNotificationHelper.EXTRA_OPEN_CHAT_ID, target.first)
                                putExtra(ChatNotificationHelper.EXTRA_OPEN_CHAT_TITLE, target.second)
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                            }
                            startActivity(chatIntent)
                        } else {
                            Toast.makeText(this, "Shared to ${selectedTargets.size} chats", Toast.LENGTH_SHORT).show()
                        }
                        finish()
                    }
                )
            }
        }
    }
}

private data class ShareRecipientTarget(
    val chatId: String,
    val displayName: String,
    val subtitle: String,
    val isP2pDevice: Boolean,
    val isOnline: Boolean = false,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShareTargetPickerScreen(
    uris: List<Uri>,
    text: String,
    isForwardAction: Boolean = false,
    forwardedMessageIds: List<String> = emptyList(),
    chatsViewModel: ChatsViewModel,
    onDismiss: () -> Unit,
    onShareComplete: (List<Pair<String, String>>) -> Unit,
) {
    val chatThreadsNullable by chatsViewModel.chatThreads.collectAsState(initial = null)
    val connectedDevicesNullable by chatsViewModel.connectedChatDevices.collectAsState(initial = null)

    val isLoading = chatThreadsNullable == null || connectedDevicesNullable == null
    val chatThreads = chatThreadsNullable.orEmpty()
    val connectedDevices = connectedDevicesNullable.orEmpty()

    val selectedTargets = remember { mutableStateListOf<Pair<String, String>>() }
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    var isProcessing by remember { mutableStateOf(false) }

    val recipients = remember(connectedDevices, chatThreads) {
        val map = LinkedHashMap<String, ShareRecipientTarget>()
        for (device in connectedDevices) {
            val key = device.chatId.lowercase().trim()
            if (key.isNotBlank()) {
                map[key] = ShareRecipientTarget(
                    chatId = device.chatId,
                    displayName = device.displayName,
                    subtitle = "Paired P2P Device • ${if (device.isOnline) "Online" else "Offline"}",
                    isP2pDevice = true,
                    isOnline = device.isOnline,
                )
            }
        }
        for (thread in chatThreads) {
            val key = thread.chatId.lowercase().trim()
            if (key.isNotBlank() && !map.containsKey(key)) {
                map[key] = ShareRecipientTarget(
                    chatId = thread.chatId,
                    displayName = thread.chatTitle,
                    subtitle = thread.lastBody.ifBlank { thread.chatTitle },
                    isP2pDevice = false,
                )
            }
        }
        map.values.toList()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Send to...",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (selectedTargets.isNotEmpty()) {
                            Text(
                                text = "${selectedTargets.size} selected",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Close share picker")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                )
            )
        },
        floatingActionButton = {
            if (selectedTargets.isNotEmpty()) {
                FloatingActionButton(
                    onClick = {
                        if (isProcessing) return@FloatingActionButton
                        isProcessing = true
                        coroutineScope.launch {
                            if (isForwardAction && forwardedMessageIds.isNotEmpty()) {
                                chatsViewModel.forwardMessages(
                                    messageIds = forwardedMessageIds,
                                    targetChatIds = selectedTargets.map { it.first },
                                )
                            } else {
                                val preparedAttachments = mutableListOf<PreparedMediaAttachment>()
                                for (uri in uris) {
                                    val mime = context.contentResolver.getType(uri).orEmpty()
                                    when {
                                        mime.startsWith("image/", ignoreCase = true) -> {
                                            when (val res = ChatAttachmentHelper.preparePhotoFromUri(context, uri)) {
                                                is AttachmentPrepResult.Success -> preparedAttachments += res.value
                                                else -> {}
                                            }
                                        }
                                        mime.startsWith("video/", ignoreCase = true) -> {
                                            when (val res = ChatAttachmentHelper.prepareVideoFromUri(context, uri)) {
                                                is AttachmentPrepResult.Success -> preparedAttachments += res.value
                                                else -> {}
                                            }
                                        }
                                        else -> {
                                            when (val res = ChatAttachmentHelper.prepareFileFromUri(context, uri)) {
                                                is AttachmentPrepResult.Success -> preparedAttachments += res.value
                                                else -> {}
                                            }
                                        }
                                    }
                                }
    
                                selectedTargets.forEach { (chatId, chatTitle) ->
                                    preparedAttachments.forEach { attachment ->
                                        val msgType = when {
                                            attachment.payload.mimeType.startsWith("image/", ignoreCase = true) -> ChatMessageType.PHOTO
                                            attachment.payload.mimeType.startsWith("video/", ignoreCase = true) -> ChatMessageType.VIDEO
                                            else -> ChatMessageType.FILE
                                        }
                                        chatsViewModel.sendRichChatMessageToPeer(
                                            peer = P2pPeerConfig(peerId = chatId, name = chatTitle),
                                            chatId = chatId,
                                            chatTitle = chatTitle,
                                            messageType = msgType,
                                            body = "",
                                            payload = attachment.payload,
                                            mediaBytes = attachment.mediaBytes,
                                        )
                                    }
                                    if (text.isNotBlank()) {
                                        chatsViewModel.sendDirectChatMessageToPeer(
                                            peer = P2pPeerConfig(peerId = chatId, name = chatTitle),
                                            chatId = chatId,
                                            chatTitle = chatTitle,
                                            body = text,
                                        )
                                    }
                                }
                            }
                            onShareComplete(selectedTargets.toList())
                        }
                    },
                    containerColor = Color(0xFF00A884),
                    contentColor = Color.White,
                    shape = CircleShape,
                ) {
                    if (isProcessing) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), color = Color.White, strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
                    }
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.surface
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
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
                    modifier = Modifier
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
                            text = "Loading recipients...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else if (recipients.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "No active chats or paired P2P devices found",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 80.dp)
                ) {
                    items(recipients, key = { it.chatId }) { target ->
                        val isSelected = (target.chatId to target.displayName) in selectedTargets
                        Surface(
                            onClick = {
                                val pair = target.chatId to target.displayName
                                if (isSelected) selectedTargets.remove(pair) else selectedTargets.add(pair)
                            },
                            color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.15f) else Color.Transparent,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                Box(modifier = Modifier.size(48.dp)) {
                                    Surface(
                                        shape = CircleShape,
                                        color = if (target.isP2pDevice) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                                        modifier = Modifier.fillMaxSize(),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = if (target.isP2pDevice) Icons.Default.Devices else Icons.Default.ChatBubble,
                                                contentDescription = null,
                                                tint = if (target.isP2pDevice) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                                                modifier = Modifier.size(24.dp),
                                            )
                                        }
                                    }
                                    if (isSelected) {
                                        Surface(
                                            shape = CircleShape,
                                            color = Color(0xFF00A884),
                                            border = BorderStroke(2.dp, MaterialTheme.colorScheme.surface),
                                            modifier = Modifier
                                                .size(20.dp)
                                                .align(Alignment.BottomEnd)
                                                .offset(x = 2.dp, y = 2.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Check,
                                                contentDescription = null,
                                                tint = Color.White,
                                                modifier = Modifier.padding(2.dp)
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
                }
            }
        }
    }
}
