package dev.zophop.ui.chats

import android.content.Intent
import android.content.LocusId
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentActivity
import dagger.hilt.android.AndroidEntryPoint
import dev.zophop.core.ui.AppThemeMode
import dev.zophop.core.ui.AppThemePalette
import dev.zophop.core.ui.AppTimeFormat
import dev.zophop.core.ui.ZopHopTheme
import dev.zophop.core.ui.resolveDarkTheme
import dev.zophop.domain.engine.executors.ChatNotificationHelper
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.feature.chat.domain.ChatsViewModel
import dev.zophop.feature.location.map.MapLibreStyleConfig
import dev.zophop.feature.location.map.MapLibreStyleResolver
import dev.zophop.plugin.p2p.DiscoveredMdnsPeer
import dev.zophop.plugin.p2p.P2pIdentityStore
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * Embedded, resizeable activity hosted inside Android Conversation Chat Bubbles.
 */
@AndroidEntryPoint
class ChatBubbleActivity : FragmentActivity() {
    private val viewModel: ChatsViewModel by viewModels()

    private var requestedChatId by mutableStateOf("")
    private var requestedChatTitle by mutableStateOf("")
    private var requestedPeerId by mutableStateOf("")
    private var requestedExternalReplyKey by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        val isDebug = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (!isDebug) {
            window.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE,
            )
        }

        applyBubbleIntent(intent)

        setContent {
            ChatBubbleScreenContent()
        }
    }

    @Suppress("CyclomaticComplexMethod")
    @Composable
    private fun ChatBubbleScreenContent() {
        val settings by viewModel.settings.collectAsState()
        val credentials by viewModel.credentials.collectAsState()
        val discoveredMdnsPeers by viewModel.discoveredMdnsPeers.collectAsState()
        val peerReachability by viewModel.peerReachability.collectAsState()
        val connectedChatDevices by viewModel.connectedChatDevices.collectAsState()
        val isRefreshingConnectedDevices by viewModel.isRefreshingConnectedDevices.collectAsState()
        val externalReplyVersion by viewModel.externalReplyTargetsVersion.collectAsState()
        val liveLocationSessions by viewModel.liveLocationSessions.collectAsState()
        val peerLocationPolicies by viewModel.peerLocationPolicies.collectAsState()
        val mapLibreStyleConfig = remember { MapLibreStyleConfig(MapLibreStyleResolver.DEFAULT_STYLE_URL) }

        val themeMode = AppThemeMode.fromId(settings.themeMode)
        val themePalette = AppThemePalette.fromId(settings.themePalette)
        val timeFormat = AppTimeFormat.fromId(settings.timeFormat)
        val isDark = resolveDarkTheme(themeMode)
        val view = LocalView.current
        if (!view.isInEditMode) {
            LaunchedEffect(isDark) {
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !isDark
                    isAppearanceLightNavigationBars = !isDark
                }
            }
        }

        val connectedDevice =
            remember(requestedChatId, requestedChatTitle, requestedPeerId, connectedChatDevices) {
                val byPeerId =
                    if (requestedPeerId.isNotBlank()) {
                        connectedChatDevices.firstOrNull {
                            it.peer.peerId.equals(requestedPeerId, ignoreCase = true)
                        }
                    } else {
                        null
                    }
                byPeerId
                    ?: findConnectedDeviceForChat(requestedChatId, requestedChatTitle, connectedChatDevices)
                    ?: resolveFallbackConnectedDevice(
                        peerId = requestedPeerId,
                        credentials = credentials,
                        discoveredMdnsPeers = discoveredMdnsPeers,
                        peerReachability = peerReachability,
                    )
            }

        val effectiveChatId =
            connectedDevice?.chatId ?: requestedChatId.ifBlank { requestedChatTitle }
        val effectiveChatTitle =
            connectedDevice?.displayName?.ifBlank { requestedChatTitle }
                ?: requestedChatTitle.ifBlank { effectiveChatId }
        val chatMessages by
            remember(effectiveChatId) {
                viewModel.getChatMessages(effectiveChatId)
            }.collectAsState(initial = emptyList())

        val canReplyExternal =
            remember(
                effectiveChatId,
                effectiveChatTitle,
                chatMessages,
                externalReplyVersion,
                connectedDevice,
                requestedExternalReplyKey,
            ) {
                connectedDevice == null &&
                    viewModel.hasExternalReplyTarget(
                        chatId = effectiveChatId,
                        chatTitle = effectiveChatTitle,
                        messages = chatMessages,
                        explicitKey = requestedExternalReplyKey,
                    )
            }

        LaunchedEffect(effectiveChatId) {
            if (effectiveChatId.isNotBlank() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                setLocusContext(
                    LocusId(ChatNotificationHelper.shortcutIdForChat(effectiveChatId)),
                    null,
                )
            }
        }

        val rawAliases =
            remember(requestedChatId, requestedChatTitle, requestedPeerId) {
                setOf(requestedChatId, requestedChatTitle, requestedPeerId)
                    .filter { it.isNotBlank() }
                    .toSet()
            }

        val chatReactions by
            remember(effectiveChatId) {
                viewModel.getChatReactions(effectiveChatId)
            }.collectAsState(initial = emptyList())
        val bubblePeerId = connectedDevice?.peer?.peerId.orEmpty()
        val isPeerTyping by
            remember(bubblePeerId) {
                if (bubblePeerId.isBlank()) {
                    flowOf(false)
                } else {
                    viewModel.remoteTypingState
                        .map { it[bubblePeerId] == true }
                        .distinctUntilChanged()
                }
            }.collectAsState(initial = false)

        val localIdentity by viewModel.localIdentity.collectAsState()
        var showMyProfileSheet by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            viewModel.ensureLocalIdentity()
        }
        val mentionCandidates =
            remember(connectedDevice, localIdentity) {
                buildChatMentionCandidates(connectedDevice, localIdentity)
            }

        ZopHopTheme(
            themeMode = themeMode,
            themePalette = themePalette,
            timeFormat = timeFormat,
        ) {
            Surface {
                ChatDetailScreen(
                    chatId = effectiveChatId,
                    chatTitle = effectiveChatTitle,
                    messages = chatMessages,
                    connectedDevice = connectedDevice,
                    isPeerTyping = isPeerTyping,
                    extraAliases = rawAliases,
                    isRefreshingDevice = isRefreshingConnectedDevices,
                    enableContextualActions = settings.enableSmartChatActions,
                    isBubbleMode = true,
                    reactions = chatReactions,
                    onSendTypingSignal = { isTyping ->
                        connectedDevice?.peer?.let { peer ->
                            viewModel.sendTypingSignal(peer, effectiveChatId, isTyping)
                        }
                    },
                    onRefreshDeviceStatus = { viewModel.refreshConnectedDevicesStatus() },
                    onSendMessage =
                        if (canReplyExternal) {
                            { text ->
                                viewModel.sendExternalNotificationReply(
                                    chatId = effectiveChatId,
                                    chatTitle = effectiveChatTitle,
                                    messages = chatMessages,
                                    body = text,
                                    explicitKey = requestedExternalReplyKey,
                                )
                            }
                        } else {
                            null
                        },
                    onSendMessageWithReply =
                        if (connectedDevice != null) {
                            { text, replyTo ->
                                viewModel.sendDirectChatMessageToPeer(
                                    peer = connectedDevice.peer,
                                    chatId = effectiveChatId,
                                    chatTitle = effectiveChatTitle,
                                    body = text,
                                    replyTo = replyTo,
                                )
                            }
                        } else {
                            null
                        },
                    onSendRichMessage =
                        if (connectedDevice != null) {
                            { messageType, body, payload, mediaBytes, replyTo ->
                                viewModel.sendRichChatMessageToPeer(
                                    peer = connectedDevice.peer,
                                    chatId = effectiveChatId,
                                    chatTitle = effectiveChatTitle,
                                    messageType = messageType,
                                    body = body,
                                    payload = payload,
                                    mediaBytes = mediaBytes,
                                    replyTo = replyTo,
                                )
                            }
                        } else {
                            null
                        },
                    onSendMultiPhotos =
                        if (connectedDevice != null) {
                            { attachments, caption, replyTo ->
                                viewModel.sendPhotoAlbumToPeer(
                                    peer = connectedDevice.peer,
                                    chatId = effectiveChatId,
                                    chatTitle = effectiveChatTitle,
                                    attachments = attachments,
                                    caption = caption,
                                    replyTo = replyTo,
                                )
                            }
                        } else {
                            null
                        },
                    onToggleReaction =
                        if (connectedDevice != null) {
                            { message, emoji ->
                                viewModel.toggleChatMessageReaction(
                                    message = message,
                                    emoji = emoji,
                                    targetPeerId = connectedDevice.peer.peerId,
                                )
                            }
                        } else {
                            null
                        },
                    onRetryMessage = { msgId -> viewModel.retryChatMessage(msgId) },
                    onRetryAllQueued = { viewModel.retryQueuedChatMessages(effectiveChatId) },
                    onPauseTransfer = { msgId -> viewModel.pauseChatTransfer(msgId) },
                    onCancelQueuedMessage = { msgId -> viewModel.cancelQueuedChatMessage(msgId) },
                    onBack = { finish() },
                    onMarkAsRead = { viewModel.markChatAsRead(effectiveChatId) },
                    onDeleteMessage = { msgId -> viewModel.deleteChatMessage(msgId) },
                    onDeleteMessageForEveryone = { msgId -> viewModel.deleteChatMessageForEveryone(msgId) },
                    onDeleteMessageWithMedia = { msgId, deleteMedia -> viewModel.deleteChatMessage(msgId, deleteMedia) },
                    onDeleteMessageForEveryoneWithMedia = { msgId, deleteMedia ->
                        viewModel.deleteChatMessageForEveryone(msgId, deleteMedia)
                    },
                    onDeleteChat = {
                        viewModel.deleteChatThread(effectiveChatId)
                        finish()
                    },
                    liveLocationSessions = liveLocationSessions,
                    peerLocationPolicies = peerLocationPolicies,
                    mapLibreStyleConfig = mapLibreStyleConfig,
                    onStartTimedLiveLocation =
                        if (connectedDevice != null) {
                            { durationMs, isApproximate ->
                                viewModel.startTimedLiveLocation(
                                    peerId = connectedDevice.peer.peerId,
                                    chatId = effectiveChatId,
                                    durationMs = durationMs,
                                    isApproximate = isApproximate,
                                )
                            }
                        } else {
                            null
                        },
                    onStopTimedLiveLocation =
                        if (connectedDevice != null) {
                            { viewModel.stopTimedLiveLocation(connectedDevice.peer.peerId) }
                        } else {
                            null
                        },
                    onSetAlwaysLiveLocation =
                        if (connectedDevice != null) {
                            { enabled, isApproximate, sendAnchor ->
                                viewModel.setAlwaysLiveLocation(
                                    peerId = connectedDevice.peer.peerId,
                                    chatId = effectiveChatId,
                                    enabled = enabled,
                                    isApproximate = isApproximate,
                                    sendAnchorMessage = sendAnchor,
                                )
                            }
                        } else {
                            null
                        },
                    onRequestPeerLiveLocation =
                        if (connectedDevice != null) {
                            { sessionId ->
                                viewModel.requestPeerLiveLocation(
                                    peerId = connectedDevice.peer.peerId,
                                    chatId = effectiveChatId,
                                    sessionId = sessionId,
                                )
                            }
                        } else {
                            null
                        },
                    onSendWatchHeartbeat =
                        if (connectedDevice != null) {
                            { sessionId, isStart ->
                                viewModel.sendLiveLocationWatchHeartbeat(
                                    peerId = connectedDevice.peer.peerId,
                                    chatId = effectiveChatId,
                                    sessionId = sessionId,
                                    isStart = isStart,
                                )
                            }
                        } else {
                            null
                        },
                    onSendWatchStop =
                        if (connectedDevice != null) {
                            { sessionId ->
                                viewModel.sendLiveLocationWatchStop(
                                    peerId = connectedDevice.peer.peerId,
                                    chatId = effectiveChatId,
                                    sessionId = sessionId,
                                )
                            }
                        } else {
                            null
                        },
                    mentionCandidates = mentionCandidates,
                    selfUsername = localIdentity?.username.orEmpty(),
                    onOpenMyProfile = { showMyProfileSheet = true },
                )

                if (showMyProfileSheet) {
                    MyProfileSheet(
                        chatsViewModel = viewModel,
                        onDismiss = { showMyProfileSheet = false },
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.refreshSettings()
        viewModel.syncP2pListenerAndService()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyBubbleIntent(intent)
    }

    private fun applyBubbleIntent(intent: Intent?) {
        val chatId = intent?.getStringExtra(ChatNotificationHelper.EXTRA_OPEN_CHAT_ID).orEmpty()
        val chatTitle = intent?.getStringExtra(ChatNotificationHelper.EXTRA_OPEN_CHAT_TITLE).orEmpty()
        val peerId = intent?.getStringExtra(ChatNotificationHelper.EXTRA_PEER_ID).orEmpty()
        val extReplyKey =
            intent?.getStringExtra(ChatNotificationHelper.EXTRA_EXTERNAL_REPLY_KEY).orEmpty()
        val notifId = intent?.getIntExtra(ChatNotificationHelper.EXTRA_CHAT_NOTIFICATION_ID, -1) ?: -1

        if (chatId.isNotBlank() || chatTitle.isNotBlank()) {
            requestedChatId =
                chatId.ifBlank {
                    if (peerId.isNotBlank()) peerChatId(peerId) else ChatNotificationHelper.normalizeChatKey(chatTitle)
                }
            requestedChatTitle = chatTitle.ifBlank { chatId }
            requestedPeerId = peerId
            requestedExternalReplyKey = extReplyKey
            ChatNotificationHelper.cancelChatNotificationsAsync(
                context = this,
                identifiers = listOfNotNull(requestedChatId, requestedChatTitle, peerId.takeIf { it.isNotBlank() }),
                explicitNotificationId = notifId,
                preserveActiveBubbles = true,
            )
        } else if (requestedChatId.isBlank()) {
            finish()
        }
    }

    private fun resolveFallbackConnectedDevice(
        peerId: String,
        credentials: List<Credential>,
        discoveredMdnsPeers: List<DiscoveredMdnsPeer>,
        peerReachability: Map<String, Boolean>,
    ): ConnectedChatDevice? {
        if (peerId.isBlank()) return null
        val peer =
            credentials
                .asSequence()
                .filter { it.type.equals(CredentialType.P2P_PEER, ignoreCase = true) }
                .map(P2pIdentityStore::credentialToPeer)
                .firstOrNull { it.peerId.equals(peerId, ignoreCase = true) }
                ?: return null
        val displayName = peer.deviceName.ifBlank { peer.name }.ifBlank { "Peer ${peer.peerId.take(6)}" }
        val isMdnsNearby = discoveredMdnsPeers.any { it.peerId.equals(peer.peerId, ignoreCase = true) }
        return ConnectedChatDevice(
            peer = peer,
            displayName = displayName,
            chatId = peerChatId(peer.peerId),
            isMdnsNearby = isMdnsNearby,
            isOnline = isMdnsNearby || peerReachability[peer.peerId] == true,
            endpointLabel = peer.primaryEndpoint.ifBlank { peer.fallbackEndpoint },
            lastSeenAt = peer.lastSeenAt,
        )
    }
}
