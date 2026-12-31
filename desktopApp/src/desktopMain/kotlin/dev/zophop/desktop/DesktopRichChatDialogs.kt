package dev.zophop.desktop

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Forward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.zophop.core.ui.formatClockTime
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.feature.calls.domain.P2pCallMediaType
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.ui.chats.peerChatId

@Composable
internal fun DesktopDeleteMessagesConfirmDialog(
    container: DesktopAppContainer,
    messagesToDelete: List<ChatMessageEntity>,
    onConfirmDelete: (deleteLocalMedia: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val count = messagesToDelete.size
    val mediaCount =
        remember(messagesToDelete) {
            messagesToDelete.count { m ->
                val payload = ChatRichContentCodec.parsePayload(m.payloadJson) ?: return@count false
                val mediaId = payload.mediaId.trim()
                mediaId.isNotEmpty() &&
                    container.resolveMediaFile(mediaId, payload.fileName)?.exists() == true
            }
        }
    var deleteLocalMedia by remember(messagesToDelete) { mutableStateOf(mediaCount > 0) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (count == 1) "Delete Message?" else "Delete $count Messages?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (count == 1) {
                        "Are you sure you want to delete this message? This action cannot be undone."
                    } else {
                        "Are you sure you want to delete these $count messages? This action cannot be undone."
                    },
                )
                if (mediaCount > 0) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clickable { deleteLocalMedia = !deleteLocalMedia }
                                .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Checkbox(
                            checked = deleteLocalMedia,
                            onCheckedChange = { deleteLocalMedia = it },
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                if (mediaCount == 1) {
                                    "Also delete media file from this computer"
                                } else {
                                    "Also delete $mediaCount media files from this computer"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                "Uncheck to keep the file in local storage.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmDelete(deleteLocalMedia) },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
            ) {
                Text("Delete")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
internal fun DesktopPeerProfileDialog(
    targetPeer: P2pPeerConfig,
    isNearby: Boolean,
    canCallMedia: Boolean,
    onStartCall: (peer: P2pPeerConfig, peerName: String, chatId: String, mediaType: P2pCallMediaType) -> Unit,
    onCallsDisabledNotice: () -> Unit,
    onDismiss: () -> Unit,
) {
    val peerName = targetPeer.name.ifBlank { targetPeer.deviceName }.ifBlank { targetPeer.peerId }
    val targetChatId = peerChatId(targetPeer.peerId)
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.widthIn(max = 560.dp),
        ) {
            DesktopCallPeerProfileView(
                peer = targetPeer,
                isNearby = isNearby,
                onAudioCall = {
                    onDismiss()
                    if (canCallMedia) {
                        onStartCall(targetPeer, peerName, targetChatId, P2pCallMediaType.AUDIO)
                    } else {
                        onCallsDisabledNotice()
                    }
                },
                onVideoCall = {
                    onDismiss()
                    if (canCallMedia) {
                        onStartCall(targetPeer, peerName, targetChatId, P2pCallMediaType.VIDEO)
                    } else {
                        onCallsDisabledNotice()
                    }
                },
                onClose = onDismiss,
            )
        }
    }
}

@Composable
internal fun DesktopForwardMessageDialog(
    msgToForward: ChatMessageEntity,
    peers: List<P2pPeerConfig>,
    onForwardToPeer: (targetPeer: P2pPeerConfig, forwardBody: String, targetName: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val preview = remember(msgToForward) { formatDesktopMessagePreview(msgToForward).replace('\n', ' ') }
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.widthIn(min = 340.dp, max = 460.dp),
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Forward Message", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Close", modifier = Modifier.size(18.dp))
                    }
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = preview.ifBlank { msgToForward.body },
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(10.dp),
                    )
                }
                if (peers.isEmpty()) {
                    Text(
                        "No paired peers available to forward to.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        peers.forEach { targetPeer ->
                            val targetName =
                                targetPeer.name.ifBlank { targetPeer.deviceName }.ifBlank { targetPeer.peerId }
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            val forwardBody =
                                                if (msgToForward.messageType == ChatMessageType.TEXT) {
                                                    msgToForward.body
                                                } else {
                                                    formatDesktopMessagePreview(msgToForward)
                                                }
                                            onForwardToPeer(targetPeer, forwardBody, targetName)
                                        }.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                PeerAvatar(name = targetName, sizeDp = 34, avatarUri = targetPeer.avatarUri)
                                Text(
                                    targetName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Icon(
                                    Icons.AutoMirrored.Filled.Forward,
                                    contentDescription = "Forward to $targetName",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DesktopMessageInfoDialog(
    infoMsg: ChatMessageEntity,
    use24Hour: Boolean,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.widthIn(min = 340.dp, max = 460.dp),
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Message Info", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Close", modifier = Modifier.size(18.dp))
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                val formattedTime = formatClockTime(infoMsg.timestamp, use24Hour = use24Hour)
                val infoRows =
                    listOfNotNull(
                        "Sender" to infoMsg.sender.ifBlank { "Unknown" },
                        "Direction" to infoMsg.direction,
                        "Type" to infoMsg.messageType,
                        "Status" to infoMsg.deliveryStatus.ifBlank { "UNKNOWN" },
                        "Timestamp" to "$formattedTime (${infoMsg.timestamp})",
                        infoMsg.takeIf { it.isEdited && it.editedAt > 0L }?.let {
                            "Edited at" to formatClockTime(it.editedAt, use24Hour = use24Hour)
                        },
                        infoMsg.errorMessage.takeIf { it.isNotBlank() }?.let { "Error" to it },
                        "Pinned" to if (infoMsg.isPinned) "Yes" else "No",
                        "Starred" to if (infoMsg.isStarred) "Yes" else "No",
                        "Message ID" to infoMsg.id,
                    )
                infoRows.forEach { (k, v) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            k,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(12.dp))
                        SelectionContainer {
                            Text(
                                v,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
