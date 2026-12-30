package dev.zophop.ui.chats

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zophop.data.PeerProfileImageStore
import dev.zophop.feature.chat.domain.ChatLiveLocationSession
import dev.zophop.feature.location.map.MapLibreStyleConfig
import dev.zophop.feature.location.map.MapLibreStyleResolver
import dev.zophop.feature.location.ui.FullScreenLiveMapViewer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewChatDevicesScreen(
    devices: List<ConnectedChatDevice>,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onSelectDevice: (ConnectedChatDevice) -> Unit,
    liveLocationSessions: Map<String, ChatLiveLocationSession> = emptyMap(),
    mapLibreStyleConfig: MapLibreStyleConfig = MapLibreStyleConfig(MapLibreStyleResolver.DEFAULT_STYLE_URL),
    onRequestPeerLiveLocation: ((peerId: String, chatId: String, sessionId: String) -> Unit)? = null,
    onSendWatchHeartbeat: ((peerId: String, chatId: String, sessionId: String, isStart: Boolean) -> Unit)? = null,
    onSendWatchStop: ((peerId: String, chatId: String, sessionId: String) -> Unit)? = null,
    onOpenPairing: () -> Unit = {},
    onOpenChatSettings: () -> Unit = {},
    listenerBanner: (@Composable () -> Unit)? = null,
    onBack: () -> Unit,
) {
    var liveMapViewerTarget by remember { mutableStateOf<Pair<ChatLiveLocationSession, ConnectedChatDevice>?>(null) }
    var isSearchOpen by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val searchFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(isSearchOpen) {
        if (isSearchOpen) {
            withFrameNanos { }
            searchFocusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    BackHandler(enabled = true) {
        if (isSearchOpen) {
            isSearchOpen = false
            searchQuery = ""
        } else {
            onBack()
        }
    }

    val filteredDevices =
        remember(devices, searchQuery) {
            val q = searchQuery.trim()
            if (q.isBlank()) {
                devices
            } else {
                devices.filter { device ->
                    device.displayName.contains(q, ignoreCase = true) ||
                        device.peer.deviceName.contains(q, ignoreCase = true) ||
                        device.peer.username.contains(q, ignoreCase = true) ||
                        device.endpointLabel.contains(q, ignoreCase = true)
                }
            }
        }

    Scaffold(
        topBar = {
            if (isSearchOpen) {
                TopAppBar(
                    title = {
                        TextField(
                            value = searchQuery,
                            onValueChange = { updated ->
                                searchQuery = updated.replace('\n', ' ').replace('\r', ' ')
                            },
                            placeholder = {
                                Text(
                                    text = "Search connected devices…",
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            textStyle = MaterialTheme.typography.bodyLarge,
                            singleLine = true,
                            maxLines = 1,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            colors =
                                TextFieldDefaults.colors(
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent,
                                    focusedIndicatorColor = Color.Transparent,
                                    unfocusedIndicatorColor = Color.Transparent,
                                ),
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .focusRequester(searchFocusRequester),
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                isSearchOpen = false
                                searchQuery = ""
                            },
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Close device search",
                            )
                        }
                    },
                    actions = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(
                                    imageVector = Icons.Default.Clear,
                                    contentDescription = "Clear search",
                                )
                            }
                        }
                    },
                    colors =
                        TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        ),
                )
            } else {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = "New chat",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text =
                                    if (devices.isEmpty()) {
                                        "No paired devices"
                                    } else {
                                        "${devices.size} connected ${if (devices.size == 1) "device" else "devices"}"
                                    },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back to Chats",
                            )
                        }
                    },
                    actions = {
                        if (devices.isNotEmpty()) {
                            IconButton(onClick = { isSearchOpen = true }) {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = "Search connected devices",
                                )
                            }
                        }
                        IconButton(
                            onClick = onOpenChatSettings,
                            modifier = Modifier.testTag("new_chat_settings_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = "Chat settings",
                            )
                        }
                        IconButton(
                            onClick = onRefresh,
                            enabled = !isRefreshing,
                        ) {
                            if (isRefreshing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Refresh connected devices",
                                )
                            }
                        }
                    },
                    colors =
                        TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        ),
                )
            }
        },
    ) { innerPadding ->
        if (filteredDevices.isEmpty()) {
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
            ) {
                listenerBanner?.invoke()
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    OutlinedCard(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Devices,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(44.dp),
                            )
                            Text(
                                text = if (devices.isEmpty()) "No Connected Devices" else "No Matching Devices",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text =
                                    if (devices.isEmpty()) {
                                        "Pair a peer device in the Vault tab to start an encrypted P2P chat."
                                    } else {
                                        "Try another device name or connection type."
                                    },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Button(onClick = onOpenPairing) {
                                    Icon(
                                        imageVector = Icons.Default.QrCode2,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Pair Device")
                                }
                                OutlinedButton(onClick = onRefresh, enabled = !isRefreshing) {
                                    Icon(
                                        imageVector = Icons.Default.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Refresh")
                                }
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                contentPadding = PaddingValues(vertical = 8.dp),
            ) {
                if (listenerBanner != null) {
                    item(key = "p2p_listener_banner", contentType = "listener_banner") {
                        listenerBanner()
                    }
                }
                item(key = "pair_new_device_action") {
                    Surface(
                        onClick = onOpenPairing,
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(44.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.QrCode2,
                                        contentDescription = "Pair Device QR",
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(24.dp),
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Pair New Device",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "Scan QR code or enter address to connect phone or tablet",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowForwardIos,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }

                item(key = "connected_devices_header") {
                    Text(
                        text = "Connected devices",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }

                items(
                    items = filteredDevices,
                    key = { it.peer.peerId },
                    contentType = { "device_row" },
                ) { device ->
                    val incomingLiveSession =
                        liveLocationSessions.values.firstOrNull {
                            !it.isOutgoing &&
                                (it.peerId == device.peer.peerId || it.chatId == device.chatId) &&
                                it.isEffectivelyActive()
                        }
                    NewChatDeviceRow(
                        device = device,
                        query = searchQuery,
                        onClick = { onSelectDevice(device) },
                        onViewIncomingLocation =
                            incomingLiveSession?.let { session ->
                                { liveMapViewerTarget = session to device }
                            },
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 78.dp, end = 16.dp),
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    )
                }
            }
        }
    }

    liveMapViewerTarget?.let { (initialSession, linkedDevice) ->
        DeviceLiveMapViewerDialog(
            initialSession = initialSession,
            linkedDevice = linkedDevice,
            liveLocationSessions = liveLocationSessions,
            mapLibreStyleConfig = mapLibreStyleConfig,
            onDismiss = { liveMapViewerTarget = null },
            onRequestPeerLiveLocation = onRequestPeerLiveLocation,
            onSendWatchHeartbeat = onSendWatchHeartbeat,
            onSendWatchStop = onSendWatchStop,
        )
    }
}

@Suppress("LongParameterList")
@Composable
private fun DeviceLiveMapViewerDialog(
    initialSession: ChatLiveLocationSession,
    linkedDevice: ConnectedChatDevice,
    liveLocationSessions: Map<String, ChatLiveLocationSession>,
    mapLibreStyleConfig: MapLibreStyleConfig,
    onDismiss: () -> Unit,
    onRequestPeerLiveLocation: ((peerId: String, chatId: String, sessionId: String) -> Unit)?,
    onSendWatchHeartbeat: ((peerId: String, chatId: String, sessionId: String, isStart: Boolean) -> Unit)?,
    onSendWatchStop: ((peerId: String, chatId: String, sessionId: String) -> Unit)?,
) {
    val candidateById = initialSession.sessionId.takeIf { it.isNotBlank() }?.let { liveLocationSessions[it] }
    val liveSession =
        if (candidateById != null && candidateById.isEffectivelyActive()) {
            candidateById
        } else {
            liveLocationSessions.values
                .filter { !it.isOutgoing && it.peerId == initialSession.peerId && it.isEffectivelyActive() }
                .maxByOrNull { it.updatedAtMs }
                ?: candidateById
                ?: initialSession
        }
    val active = liveSession.isEffectivelyActive()
    FullScreenLiveMapViewer(
        title = linkedDevice.displayName,
        latitude = liveSession.latitude,
        longitude = liveSession.longitude,
        accuracyMeters = liveSession.accuracyMeters,
        updatedAtMs = liveSession.updatedAtMs,
        mode = liveSession.mode,
        isLiveActive = active,
        isOutgoing = false,
        isApproximate = liveSession.isApproximate,
        expiresAtMs = liveSession.expiresAtMs,
        styleConfig = mapLibreStyleConfig,
        markerTitle = linkedDevice.displayName,
        markerAvatarUri = linkedDevice.peer.avatarUri,
        markerPeerId = linkedDevice.peer.peerId,
        onDismiss = onDismiss,
        onRefreshNow =
            if (active && liveSession.sessionId.isNotBlank()) {
                { onRequestPeerLiveLocation?.invoke(liveSession.peerId, liveSession.chatId, liveSession.sessionId) }
            } else {
                null
            },
        onSendWatchHeartbeat =
            if (active && liveSession.sessionId.isNotBlank()) {
                { isStart ->
                    onSendWatchHeartbeat?.invoke(liveSession.peerId, liveSession.chatId, liveSession.sessionId, isStart)
                }
            } else {
                null
            },
        onSendWatchStop =
            if (active && liveSession.sessionId.isNotBlank()) {
                {
                    onSendWatchStop?.invoke(liveSession.peerId, liveSession.chatId, liveSession.sessionId)
                }
            } else {
                null
            },
    )
}

@Composable
private fun NewChatDeviceRow(
    device: ConnectedChatDevice,
    query: String,
    onClick: () -> Unit,
    onViewIncomingLocation: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val initials = remember(device.displayName) { computeChatInitials(device.displayName) }
    val peerAvatarUri = device.peer.avatarUri
    val peerId = device.peer.peerId
    val initialAvatarBitmap =
        remember(peerAvatarUri, peerId, device.displayName) {
            PeerProfileImageStore
                .getCachedBitmapForPeer(
                    pathOrUri = peerAvatarUri,
                    peerId = peerId,
                    name = device.displayName,
                    maxDimPx = 128,
                )?.asImageBitmap()
        }
    val avatarBitmap by produceState<ImageBitmap?>(
        initialValue = initialAvatarBitmap,
        peerAvatarUri,
        peerId,
        device.displayName,
    ) {
        value =
            withContext(Dispatchers.IO) {
                val path =
                    PeerProfileImageStore.resolvePeerImagePath(
                        context = context,
                        pathOrUri = peerAvatarUri,
                        peerId = peerId,
                        name = device.displayName,
                    )
                if (path.isNotBlank()) {
                    PeerProfileImageStore.loadBitmap(context, path, maxDimPx = 128)?.asImageBitmap()
                } else {
                    null
                }
            }
    }
    val statusText =
        buildString {
            if (device.peer.username.isNotBlank()) {
                append("@${device.peer.username}")
                append(" • ")
            }
            append(if (device.isOnline) "Online" else "Paired")
            if (device.endpointLabel.isNotBlank()) {
                append(" • ")
                append(device.endpointLabel)
            }
            if (device.peer.deviceName.isNotBlank() &&
                !device.peer.deviceName.equals(device.displayName, ignoreCase = true)
            ) {
                append(" • ")
                append(device.peer.deviceName)
            }
        }

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(modifier = Modifier.size(48.dp)) {
            Box(
                modifier =
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                val currentAvatar = avatarBitmap
                if (currentAvatar != null) {
                    Image(
                        bitmap = currentAvatar,
                        contentDescription = device.displayName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Text(
                        text = initials,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            Box(
                modifier =
                    Modifier
                        .size(13.dp)
                        .align(Alignment.BottomEnd)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(2.dp)
                        .clip(CircleShape)
                        .background(
                            if (device.isOnline) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                            },
                        ),
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val highlightAccent = MaterialTheme.colorScheme.primary
            Text(
                text =
                    buildHighlightedText(
                        text = device.displayName,
                        query = query,
                        highlightColor = highlightAccent,
                        highlightBackground = highlightAccent.copy(alpha = 0.18f),
                    ),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall,
                color =
                    if (device.isOnline) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (onViewIncomingLocation != null) {
            Surface(
                onClick = onViewIncomingLocation,
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier.testTag("device_live_location_chip"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.LocationOn,
                        contentDescription = "View live location on map",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = "View map",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }

        if (device.unreadCount > 0) {
            Box(
                modifier =
                    Modifier
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (device.unreadCount > 99) "99+" else device.unreadCount.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
    }
}
