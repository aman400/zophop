package dev.zophop.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Headset
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.StopScreenShare
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.core.ui.formatClockTime
import dev.zophop.core.ui.rememberUse24HourTime
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.feature.calls.domain.CallAudioRoute
import dev.zophop.feature.calls.domain.CallPhase
import dev.zophop.feature.calls.domain.CallSessionState
import dev.zophop.feature.calls.domain.P2pCallMediaType
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.ui.chats.peerChatId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

@Composable
fun DesktopCallsPane(
    container: DesktopAppContainer,
    onOpenChat: () -> Unit = {},
) {
    val credentials by container.credentialRepository.getAllCredentialsFlow().collectAsState(emptyList())
    val mdnsPeers by container.mdnsManager.discoveredPeers.collectAsState()
    val syncedCompanionPeers by container.companionClient.syncedPeers.collectAsState()
    val companionState by container.companionClient.state.collectAsState()
    val profileImageVersion by DesktopProfileImageStore.imageVersion.collectAsState()
    val peers =
        remember(
            credentials,
            syncedCompanionPeers,
            companionState.operatingMode,
            companionState.primaryPeerId,
            profileImageVersion,
        ) {
            val localPeers = parsePeers(credentials)
            if (companionState.operatingMode == dev.zophop.data.AppSettings.DESKTOP_MODE_COMPANION) {
                val combined = LinkedHashMap<String, dev.zophop.plugin.p2p.P2pPeerConfig>()
                syncedCompanionPeers.forEach { sp ->
                    combined[sp.peerId] =
                        dev.zophop.plugin.p2p.P2pPeerConfig(
                            peerId = sp.peerId,
                            name = sp.name.ifBlank { sp.deviceName },
                            deviceName = sp.deviceName,
                            username = sp.username,
                            primaryEndpoint = sp.primaryEndpoint,
                            fallbackEndpoint = sp.fallbackEndpoint,
                            lastSeenAt = sp.lastSeenAt,
                            avatarUri =
                                DesktopProfileImageStore.resolvePeerImagePath(
                                    container.profileDir,
                                    sp.peerId,
                                    isCover = false,
                                ),
                            coverUri =
                                DesktopProfileImageStore.resolvePeerImagePath(
                                    container.profileDir,
                                    sp.peerId,
                                    isCover = true,
                                ),
                        )
                }
                localPeers
                    .filter { !it.peerId.equals(companionState.primaryPeerId, ignoreCase = true) }
                    .forEach { combined.putIfAbsent(it.peerId, it) }
                combined.values.toList()
            } else {
                localPeers
            }
        }
    val callState by container.callCoordinator.sessionState.collectAsState()
    val remoteVideoFrame by container.callMediaEngine.remoteVideoFrame.collectAsState()
    val localVideoFrame by container.callMediaEngine.localVideoFrame.collectAsState()

    var searchQuery by remember { mutableStateOf("") }
    var selectedPeerId by remember { mutableStateOf<String?>(null) }
    var showMissedOnly by remember { mutableStateOf(false) }
    var callHistory by remember { mutableStateOf<List<ChatMessageEntity>>(emptyList()) }
    val threads by container.chatRepository.getChatThreadsFlow().collectAsState(emptyList())
    val canCallMedia =
        companionState.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.CALL_CONTROL) &&
            companionState.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.CALL_MEDIA)
    val canReadCallHistory =
        companionState.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.CALL_HISTORY_READ)
    val use24Hour = rememberUse24HourTime()

    LaunchedEffect(threads, canReadCallHistory) {
        if (!canReadCallHistory) {
            callHistory = emptyList()
            return@LaunchedEffect
        }
        val history =
            withContext(Dispatchers.IO) {
                threads
                    .filter { it.chatId.startsWith("p2p:") }
                    .flatMap { thread ->
                        container.chatRepository
                            .getMessagesForChatFlow(thread.chatId, 100)
                            .first()
                            .filter { it.messageType.equals(ChatMessageType.CALL, ignoreCase = true) }
                    }.sortedByDescending { it.timestamp }
                    .take(100)
            }
        callHistory = history
    }

    val filteredPeers =
        remember(peers, searchQuery) {
            val q = searchQuery.trim().lowercase()
            if (q.isBlank()) {
                peers
            } else {
                peers.filter {
                    it.name.lowercase().contains(q) ||
                        it.deviceName.lowercase().contains(q) ||
                        it.username.lowercase().contains(q) ||
                        it.peerId.lowercase().contains(q)
                }
            }
        }
    val filteredHistory =
        remember(callHistory, searchQuery, showMissedOnly) {
            val q = searchQuery.trim().lowercase()
            callHistory.filter { msg ->
                val payload = ChatRichContentCodec.parsePayload(msg.payloadJson)
                val outcome = payload?.callOutcome.orEmpty()
                val isMissed = outcome.contains("MISSED", ignoreCase = true)
                val matchesFilter = !showMissedOnly || isMissed
                val matchesQuery =
                    q.isBlank() ||
                        msg.chatTitle.lowercase().contains(q) ||
                        msg.sender.lowercase().contains(q) ||
                        msg.targetPeerId.lowercase().contains(q)
                matchesFilter && matchesQuery
            }
        }
    val selectedPeer = remember(peers, selectedPeerId) { peers.firstOrNull { it.peerId == selectedPeerId } }

    Row(modifier = Modifier.fillMaxSize()) {
        // Left WhatsApp-style Calls Sidebar
        Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
            modifier = Modifier.width(340.dp).fillMaxHeight(),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Text(
                    "Calls",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 10.dp),
                )
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search contacts", style = MaterialTheme.typography.bodySmall) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "Clear search", modifier = Modifier.size(16.dp))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors =
                        OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            unfocusedBorderColor = Color.Transparent,
                        ),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                )
                if (canReadCallHistory) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = !showMissedOnly,
                            onClick = { showMissedOnly = false },
                            label = { Text("All") },
                        )
                        FilterChip(
                            selected = showMissedOnly,
                            onClick = { showMissedOnly = true },
                            label = { Text("Missed") },
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                if (filteredHistory.isEmpty() && (showMissedOnly || filteredPeers.isEmpty())) {
                    Column(
                        Modifier.fillMaxSize().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        val trimmed = searchQuery.trim()
                        Text(
                            when {
                                trimmed.isNotEmpty() -> "No calls or contacts matching \"$trimmed\""
                                showMissedOnly -> "No missed calls."
                                else -> "No paired contacts available to call."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (trimmed.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            TextButton(onClick = { searchQuery = "" }) {
                                Text("Clear search")
                            }
                        }
                    }
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        if (filteredHistory.isNotEmpty()) {
                            item(key = "header_call_history") {
                                Text(
                                    "Recent Calls",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                )
                            }
                            itemsIndexed(
                                items = filteredHistory,
                                key = { _, msg -> "call_${msg.id}" },
                                contentType = { _, _ -> "call_history_row" },
                            ) { _, msg ->
                                val payload =
                                    remember(msg.id, msg.payloadJson) {
                                        ChatRichContentCodec.parsePayload(msg.payloadJson)
                                    }
                                val isVideo = payload?.callMediaType.equals("VIDEO", ignoreCase = true)
                                val isOutgoing = msg.direction == ChatDirection.OUTGOING
                                val isMissed = payload?.callOutcome.orEmpty().contains("MISSED", ignoreCase = true)
                                val peerId =
                                    msg.targetPeerId.ifBlank { msg.chatId.removePrefix("p2p:") }
                                val matchedPeer =
                                    remember(peerId, peers) {
                                        peers.firstOrNull { it.peerId.equals(peerId, ignoreCase = true) }
                                    }
                                val displayName =
                                    matchedPeer?.let { it.name.ifBlank { it.deviceName } }
                                        ?: msg.chatTitle.ifBlank { msg.sender }.ifBlank { peerId.take(8) }
                                val durationSec = payload?.callDurationSeconds ?: 0L
                                val subtitle =
                                    buildString {
                                        append(
                                            when {
                                                isMissed -> "Missed"
                                                isOutgoing -> "Outgoing"
                                                else -> "Incoming"
                                            },
                                        )
                                        append(" • ")
                                        append(formatClockTime(msg.timestamp, use24Hour = use24Hour))
                                        if (durationSec > 0L) {
                                            append(" • ${durationSec / 60}:${(durationSec % 60).toString().padStart(2, '0')}")
                                        }
                                    }
                                Row(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .clickable { selectedPeerId = peerId }
                                            .padding(horizontal = 14.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    PeerAvatar(name = displayName, sizeDp = 40, avatarUri = matchedPeer?.avatarUri.orEmpty())
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            displayName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color =
                                                if (isMissed) {
                                                    MaterialTheme.colorScheme.error
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Icon(
                                                imageVector =
                                                    when {
                                                        isMissed -> Icons.AutoMirrored.Filled.CallMissed
                                                        isOutgoing -> Icons.AutoMirrored.Filled.CallMade
                                                        else -> Icons.AutoMirrored.Filled.CallReceived
                                                    },
                                                contentDescription = null,
                                                tint =
                                                    if (isMissed) {
                                                        MaterialTheme.colorScheme.error
                                                    } else {
                                                        MaterialTheme.colorScheme.primary
                                                    },
                                                modifier = Modifier.size(14.dp),
                                            )
                                            Text(
                                                subtitle,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    IconButton(
                                        enabled = canCallMedia,
                                        onClick = {
                                            container.callCoordinator.startOutgoingCall(
                                                peerId = peerId,
                                                peerName = displayName,
                                                chatId = peerChatId(peerId),
                                                mediaType = if (isVideo) P2pCallMediaType.VIDEO else P2pCallMediaType.AUDIO,
                                            )
                                        },
                                    ) {
                                        Icon(
                                            if (isVideo) Icons.Default.Videocam else Icons.Default.Call,
                                            contentDescription = if (isVideo) "Video Call" else "Audio Call",
                                            tint =
                                                if (canCallMedia) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                                },
                                        )
                                    }
                                }
                            }
                            if (!showMissedOnly && filteredPeers.isNotEmpty()) {
                                item(key = "header_contacts") {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                                    Text(
                                        "Contacts",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                    )
                                }
                            }
                        }
                        if (!showMissedOnly) {
                            itemsIndexed(
                                items = filteredPeers,
                                key = { _, peer -> peer.peerId },
                                contentType = { _, _ -> "call_peer_row" },
                            ) { index, peer ->
                                val peerName = peer.name.ifBlank { peer.deviceName }.ifBlank { peer.peerId }
                                val chatId = peerChatId(peer.peerId)
                                val isNearby = remember(peer.peerId, mdnsPeers) { mdnsPeers.any { it.peerId == peer.peerId } }
                                val isSelected = peer.peerId == selectedPeerId
                                Row(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .background(
                                                if (isSelected) {
                                                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                                                } else {
                                                    Color.Transparent
                                                },
                                            ).clickable {
                                                selectedPeerId = peer.peerId
                                            }.padding(horizontal = 14.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    PeerAvatar(name = peerName, sizeDp = 44, avatarUri = peer.avatarUri)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            peerName,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            if (isNearby) "Online on LAN" else peer.primaryEndpoint.ifBlank { "Encrypted P2P" },
                                            style = MaterialTheme.typography.labelSmall,
                                            color =
                                                if (isNearby) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    IconButton(
                                        enabled = canCallMedia,
                                        onClick = {
                                            container.callCoordinator.startOutgoingCall(
                                                peerId = peer.peerId,
                                                peerName = peerName,
                                                chatId = chatId,
                                                mediaType = P2pCallMediaType.AUDIO,
                                            )
                                        },
                                    ) {
                                        Icon(
                                            Icons.Default.Call,
                                            contentDescription = "Audio Call",
                                            tint =
                                                if (canCallMedia) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                                },
                                        )
                                    }
                                    IconButton(
                                        enabled = canCallMedia,
                                        onClick = {
                                            container.callCoordinator.startOutgoingCall(
                                                peerId = peer.peerId,
                                                peerName = peerName,
                                                chatId = chatId,
                                                mediaType = P2pCallMediaType.VIDEO,
                                            )
                                        },
                                    ) {
                                        Icon(
                                            Icons.Default.Videocam,
                                            contentDescription = "Video Call",
                                            tint =
                                                if (canCallMedia) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                                },
                                        )
                                    }
                                }
                                if (index < filteredPeers.lastIndex) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 70.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Right WhatsApp-style Call Stage
        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
            if (callState.phase == CallPhase.IDLE) {
                if (selectedPeer != null) {
                    val peerName = selectedPeer.name.ifBlank { selectedPeer.deviceName }.ifBlank { selectedPeer.peerId }
                    val chatId = peerChatId(selectedPeer.peerId)
                    val isNearby = mdnsPeers.any { it.peerId == selectedPeer.peerId }
                    DesktopCallPeerProfileView(
                        peer = selectedPeer,
                        isNearby = isNearby,
                        onAudioCall = {
                            if (canCallMedia) {
                                container.callCoordinator.startOutgoingCall(
                                    peerId = selectedPeer.peerId,
                                    peerName = peerName,
                                    chatId = chatId,
                                    mediaType = P2pCallMediaType.AUDIO,
                                )
                            }
                        },
                        onVideoCall = {
                            if (canCallMedia) {
                                container.callCoordinator.startOutgoingCall(
                                    peerId = selectedPeer.peerId,
                                    peerName = peerName,
                                    chatId = chatId,
                                    mediaType = P2pCallMediaType.VIDEO,
                                )
                            }
                        },
                        onClose = { selectedPeerId = null },
                    )
                } else {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .size(72.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Default.Call,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(34.dp),
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(
                            "Encrypted Voice & Video Calls",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Select a contact on the left to view their profile, or tap a call button to start an encrypted WebRTC call.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                val peerAvatarUri = peers.firstOrNull { it.peerId == callState.peerId }?.avatarUri.orEmpty()
                WhatsAppCallStage(
                    container = container,
                    callState = callState,
                    peerAvatarUri = peerAvatarUri,
                    remoteVideoFrame = remoteVideoFrame,
                    localVideoFrame = localVideoFrame,
                    onOpenChat = onOpenChat,
                )
            }
        }
    }
}

@Composable
internal fun DesktopCallPeerProfileView(
    peer: P2pPeerConfig,
    isNearby: Boolean,
    onAudioCall: () -> Unit,
    onVideoCall: () -> Unit,
    onClose: () -> Unit,
) {
    val peerName = peer.name.ifBlank { peer.deviceName }.ifBlank { peer.peerId }
    val imageVersion by DesktopProfileImageStore.imageVersion.collectAsState()
    val coverBitmap by
        produceState<ImageBitmap?>(initialValue = null, key1 = peer.coverUri, key2 = imageVersion) {
            value =
                if (peer.coverUri.isNotBlank()) {
                    withContext(Dispatchers.IO) { DesktopProfileImageStore.loadBitmap(peer.coverUri) }
                } else {
                    null
                }
        }

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(modifier = Modifier.fillMaxWidth().widthIn(max = 560.dp)) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(DesktopProfileImageStore.COVER_ASPECT_RATIO)
                                .background(
                                    Brush.linearGradient(
                                        listOf(
                                            MaterialTheme.colorScheme.primaryContainer,
                                            MaterialTheme.colorScheme.secondaryContainer,
                                        ),
                                    ),
                                ),
                    ) {
                        val currentCover = coverBitmap
                        if (currentCover != null) {
                            Image(
                                bitmap = currentCover,
                                contentDescription = "$peerName cover image",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        IconButton(
                            onClick = onClose,
                            modifier =
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(10.dp)
                                    .background(Color.Black.copy(alpha = 0.45f), CircleShape),
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Close profile",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .size(96.dp)
                                    .clip(CircleShape)
                                    .border(3.dp, MaterialTheme.colorScheme.surface, CircleShape),
                        ) {
                            PeerAvatar(name = peerName, sizeDp = 96, avatarUri = peer.avatarUri)
                        }
                        Text(
                            peerName,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (peer.username.isNotBlank()) {
                            Text(
                                "@${peer.username}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color =
                                if (isNearby) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHighest
                                },
                        ) {
                            Text(
                                text = if (isNearby) "Online on LAN" else "Encrypted P2P",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color =
                                    if (isNearby) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }

                        Spacer(Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(onClick = onAudioCall) {
                                Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Audio Call")
                            }
                            OutlinedButton(onClick = onVideoCall) {
                                Icon(Icons.Default.Videocam, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Video Call")
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (peer.deviceName.isNotBlank() && peer.deviceName != peerName) {
                                ProfileDetailRow(label = "Device", value = peer.deviceName)
                            }
                            ProfileDetailRow(label = "Peer ID", value = peer.peerId, monospace = true)
                            if (peer.primaryEndpoint.isNotBlank()) {
                                ProfileDetailRow(label = "Endpoint", value = peer.primaryEndpoint, monospace = true)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileDetailRow(
    label: String,
    value: String,
    monospace: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun WhatsAppCallStage(
    container: DesktopAppContainer,
    callState: CallSessionState,
    peerAvatarUri: String,
    remoteVideoFrame: ImageBitmap?,
    localVideoFrame: ImageBitmap?,
    onOpenChat: () -> Unit = {},
) {
    var elapsedSec by remember(callState.callId, callState.connectedAtMillis) { mutableLongStateOf(0L) }
    LaunchedEffect(callState.phase, callState.connectedAtMillis) {
        if (callState.phase == CallPhase.ACTIVE && callState.connectedAtMillis > 0L) {
            while (true) {
                elapsedSec = ((System.currentTimeMillis() - callState.connectedAtMillis) / 1000L).coerceAtLeast(0L)
                delay(1000L)
            }
        } else {
            elapsedSec = 0L
        }
    }

    val statusText =
        when (callState.phase) {
            CallPhase.OUTGOING_RINGING -> "Calling..."
            CallPhase.INCOMING_RINGING -> "Incoming ${if (callState.isVideoCall) "video" else "voice"} call"
            CallPhase.CONNECTING -> "Connecting..."
            CallPhase.ACTIVE -> "%02d:%02d".format(elapsedSec / 60L, elapsedSec % 60L)
            CallPhase.RECONNECTING -> "Reconnecting..."
            CallPhase.ENDED -> callState.statusDetail.ifBlank { callState.endReason?.name ?: "Call ended" }
            CallPhase.IDLE -> ""
        }

    Surface(
        color = Color(0xFF0B141A),
        modifier = Modifier.fillMaxSize(),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Remote video or centered avatar
            if (callState.phase != CallPhase.ENDED && remoteVideoFrame != null && callState.isVideoCall) {
                Image(
                    bitmap = remoteVideoFrame,
                    contentDescription = "Remote Video",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(modifier = Modifier.size(112.dp)) {
                        PeerAvatar(name = callState.peerName.ifBlank { "Peer" }, sizeDp = 112, avatarUri = peerAvatarUri)
                        if (callState.phase == CallPhase.ENDED) {
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFFEA0038),
                                modifier = Modifier.size(34.dp).align(Alignment.BottomEnd),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.Default.CallEnd,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        callState.peerName.ifBlank { "Peer" },
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )
                    Text(
                        statusText,
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color(0xFF8696A0),
                    )
                    val normalizedStatus = statusText.trim().trimEnd('.', '…').lowercase()
                    val normalizedDetail = callState.statusDetail.trim().trimEnd('.', '…').lowercase()
                    if (normalizedDetail.isNotBlank() &&
                        normalizedDetail != normalizedStatus &&
                        callState.phase != CallPhase.ENDED
                    ) {
                        Text(
                            callState.statusDetail,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF8696A0),
                        )
                    }
                }
            }

            // Top E2E pill
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = Color(0xFF1F2C34).copy(alpha = 0.88f),
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 18.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        Icons.Default.Lock,
                        contentDescription = null,
                        tint = Color(0xFF00A884),
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        "${callState.peerName.ifBlank { "ZopHop" }} • End-to-end encrypted",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                    )
                }
            }

            if (callState.isLocalScreenSharing || callState.isRemoteScreenSharing) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color =
                        if (callState.isLocalScreenSharing) {
                            Color(0xFF00A884).copy(alpha = 0.9f)
                        } else {
                            Color(0xFF1F2C34).copy(alpha = 0.9f)
                        },
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 56.dp),
                ) {
                    Text(
                        text =
                            if (callState.isLocalScreenSharing) {
                                "You are sharing your screen"
                            } else {
                                "${callState.peerName.ifBlank { "Peer" }} is sharing screen"
                            },
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    )
                }
            }

            // Local PiP preview
            if (callState.phase != CallPhase.ENDED &&
                localVideoFrame != null &&
                callState.isVideoCall &&
                callState.isLocalVideoEnabled &&
                !callState.isLocalScreenSharing
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    shadowElevation = 6.dp,
                    modifier =
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 24.dp, bottom = 104.dp)
                            .size(width = 180.dp, height = 112.dp),
                ) {
                    Image(
                        bitmap = localVideoFrame,
                        contentDescription = "Local Video",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            // Bottom WhatsApp-style floating call dock
            Surface(
                shape = RoundedCornerShape(32.dp),
                color = Color(0xFF1F2C34).copy(alpha = 0.94f),
                tonalElevation = 6.dp,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (callState.phase == CallPhase.ENDED) {
                        Button(onClick = { container.callCoordinator.dismissEndedCall() }) {
                            Text("Done")
                        }
                    } else if (callState.phase == CallPhase.INCOMING_RINGING) {
                        IconButton(
                            onClick = { container.callCoordinator.acceptIncomingCall() },
                            modifier = Modifier.size(52.dp).clip(CircleShape).background(Color(0xFF00A884)),
                        ) {
                            Icon(Icons.Default.Call, contentDescription = "Accept", tint = Color.White)
                        }
                        IconButton(
                            onClick = { container.callCoordinator.rejectIncomingCall() },
                            modifier = Modifier.size(52.dp).clip(CircleShape).background(Color(0xFFEA0038)),
                        ) {
                            Icon(Icons.Default.CallEnd, contentDescription = "Decline", tint = Color.White)
                        }
                    } else {
                        IconButton(
                            onClick = { container.callCoordinator.setLocalVideoEnabled(!callState.isLocalVideoEnabled) },
                            modifier =
                                Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(if (callState.isLocalVideoEnabled) Color(0xFF2A3942) else Color.White),
                        ) {
                            Icon(
                                if (callState.isLocalVideoEnabled) Icons.Default.Videocam else Icons.Default.VideocamOff,
                                contentDescription = "Toggle Camera",
                                tint = if (callState.isLocalVideoEnabled) Color.White else Color.Black,
                            )
                        }
                        if (callState.isVideoCall) {
                            IconButton(
                                onClick = {
                                    if (callState.isLocalScreenSharing) {
                                        container.callCoordinator.stopScreenShare()
                                    } else {
                                        container.callCoordinator.startScreenShare()
                                    }
                                },
                                enabled = callState.phase == CallPhase.ACTIVE,
                                modifier =
                                    Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(if (callState.isLocalScreenSharing) Color.White else Color(0xFF2A3942)),
                            ) {
                                Icon(
                                    if (callState.isLocalScreenSharing) Icons.Default.StopScreenShare else Icons.Default.ScreenShare,
                                    contentDescription = if (callState.isLocalScreenSharing) "Stop Screen Share" else "Share Screen",
                                    tint = if (callState.isLocalScreenSharing) Color.Black else Color.White,
                                )
                            }
                        }
                        IconButton(
                            onClick = { container.callCoordinator.toggleMute() },
                            modifier =
                                Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(if (callState.isMuted) Color.White else Color(0xFF2A3942)),
                        ) {
                            Icon(
                                if (callState.isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                                contentDescription = "Toggle Mute",
                                tint = if (callState.isMuted) Color.Black else Color.White,
                            )
                        }
                        val isSpeakerOrExternal = callState.audioRoute != CallAudioRoute.EARPIECE
                        val routeIcon =
                            when (callState.audioRoute) {
                                CallAudioRoute.SPEAKER -> Icons.Default.VolumeUp
                                CallAudioRoute.BLUETOOTH -> Icons.Default.BluetoothAudio
                                CallAudioRoute.WIRED_HEADSET -> Icons.Default.Headset
                                CallAudioRoute.EARPIECE -> Icons.Default.PhoneInTalk
                            }
                        IconButton(
                            onClick = {
                                val nextRoute =
                                    if (callState.audioRoute == CallAudioRoute.SPEAKER) {
                                        CallAudioRoute.EARPIECE
                                    } else {
                                        CallAudioRoute.SPEAKER
                                    }
                                container.callCoordinator.selectAudioRoute(nextRoute)
                            },
                            modifier =
                                Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(if (isSpeakerOrExternal) Color.White else Color(0xFF2A3942)),
                        ) {
                            Icon(
                                routeIcon,
                                contentDescription = "Audio Output: ${callState.audioRoute.label}",
                                tint = if (isSpeakerOrExternal) Color.Black else Color.White,
                            )
                        }
                        IconButton(
                            onClick = onOpenChat,
                            modifier = Modifier.size(48.dp).clip(CircleShape).background(Color(0xFF2A3942)),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = "Open Chat", tint = Color.White)
                        }
                        IconButton(
                            onClick = { container.callCoordinator.endCall() },
                            modifier = Modifier.size(52.dp).clip(CircleShape).background(Color(0xFFEA0038)),
                        ) {
                            Icon(Icons.Default.CallEnd, contentDescription = "End Call", tint = Color.White)
                        }
                    }
                }
            }
        }
    }
}
