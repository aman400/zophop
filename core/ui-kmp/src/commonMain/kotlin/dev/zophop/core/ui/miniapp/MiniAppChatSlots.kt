package dev.zophop.core.ui.miniapp

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatRichPayload
import dev.zophop.plugin.api.miniapp.MediaRef
import kotlin.concurrent.Volatile

/**
 * Result returned when a user picks content from a mini app's attachment source
 * (e.g., Immich local media files OR a Jellyfin/Navidrome streamable card).
 */
sealed interface ChatAttachmentPickResult {
    data class LocalFiles(
        val items: List<MediaRef.LocalFile>,
    ) : ChatAttachmentPickResult

    data class StreamableCard(
        val appId: String,
        val title: String,
        val subtitle: String = "",
        val mediaRef: MediaRef.AuthenticatedStream,
        val payloadJson: String = "{}",
    ) : ChatAttachmentPickResult

    data class CustomCard(
        val appId: String,
        val cardType: String,
        val title: String,
        val payloadJson: String = "{}",
    ) : ChatAttachmentPickResult
}

/**
 * Attachment picker slot rendered dynamically in the chat `+` sheet.
 */
interface ChatAttachmentSourcePlugin {
    val id: String
    val appId: String
    val label: String
    val priority: Int
        get() = 0

    fun isAvailable(chatId: String): Boolean = true

    @Composable
    fun Icon(modifier: Modifier) {}

    @Composable
    fun PickerContent(
        chatId: String,
        onResult: (ChatAttachmentPickResult) -> Unit,
        onDismiss: () -> Unit,
    )
}

/**
 * Contextual message action slot rendered on long-press / preview actions (e.g., "Save to Immich").
 */
interface ChatMessageActionPlugin {
    val id: String
    val appId: String
    val label: String
    val priority: Int
        get() = 0

    fun isApplicable(
        message: ChatMessageEntity,
        payload: ChatRichPayload?,
    ): Boolean

    suspend fun onAction(
        messages: List<ChatMessageEntity>,
        onProgress: (String) -> Unit = {},
    ): Result<String>
}

/**
 * Lightweight bridge allowing inline bubble accessories (e.g., Suggested Replies)
 * to populate the composer draft or send a quick reply without full `ChatTransportBridge` access.
 */
interface ChatComposerBridge {
    fun setDraftText(text: String)

    fun sendQuickReply(
        chatId: String,
        text: String,
        replyToMessageId: String? = null,
    )
}

/**
 * Inline accessory slot rendered below an existing chat bubble (e.g., Suggested Replies chips).
 */
interface ChatBubbleAccessoryPlugin {
    val id: String
    val appId: String
    val priority: Int
        get() = 0

    fun appliesTo(
        message: ChatMessageEntity,
        payload: ChatRichPayload?,
    ): Boolean

    @Composable
    fun Content(
        message: ChatMessageEntity,
        payload: ChatRichPayload?,
        composerBridge: ChatComposerBridge,
        modifier: Modifier,
    )
}

/**
 * Custom renderer for `ChatMessageType.MINI_APP_CARD` messages, looked up in O(1) by [appId].
 */
interface ChatMiniAppCardRenderer {
    val appId: String

    @Composable
    fun Content(
        message: ChatMessageEntity,
        payloadJson: String,
        modifier: Modifier,
    )
}

/**
 * Standalone full-screen route contribution for mini apps such as Appointments or Periods Tracker.
 */
interface MiniAppScreenContribution {
    val appId: String
    val routeId: String
    val title: String
    val requiresBiometricLock: Boolean
        get() = false

    @Composable
    fun Screen(
        onBack: () -> Unit,
        modifier: Modifier,
    )
}

/**
 * Thread-safe registry for Chat & standalone mini-app UI slots.
 * Uses an O(1) map for `MINI_APP_CARD` lookup during timeline scrolling.
 */
@Stable
object MiniAppUiRegistry {
    @Volatile
    private var attachmentSources: List<ChatAttachmentSourcePlugin> = emptyList()

    @Volatile
    private var messageActions: List<ChatMessageActionPlugin> = emptyList()

    @Volatile
    private var bubbleAccessories: List<ChatBubbleAccessoryPlugin> = emptyList()

    @Volatile
    private var cardRenderersByAppId: Map<String, ChatMiniAppCardRenderer> = emptyMap()

    @Volatile
    private var standaloneScreensByAppId: Map<String, MiniAppScreenContribution> = emptyMap()

    fun registerAttachmentSource(plugin: ChatAttachmentSourcePlugin) {
        attachmentSources =
            (attachmentSources.filterNot { it.id == plugin.id } + plugin)
                .sortedByDescending { it.priority }
    }

    fun unregisterAttachmentSource(id: String) {
        attachmentSources = attachmentSources.filterNot { it.id == id }
    }

    fun attachmentSourcesFor(chatId: String): List<ChatAttachmentSourcePlugin> =
        attachmentSources.filter { it.isAvailable(chatId) }

    fun registerMessageAction(plugin: ChatMessageActionPlugin) {
        messageActions =
            (messageActions.filterNot { it.id == plugin.id } + plugin)
                .sortedByDescending { it.priority }
    }

    fun unregisterMessageAction(id: String) {
        messageActions = messageActions.filterNot { it.id == id }
    }

    fun messageActionsFor(
        message: ChatMessageEntity,
        payload: ChatRichPayload?,
    ): List<ChatMessageActionPlugin> = messageActions.filter { it.isApplicable(message, payload) }

    fun registerBubbleAccessory(plugin: ChatBubbleAccessoryPlugin) {
        bubbleAccessories =
            (bubbleAccessories.filterNot { it.id == plugin.id } + plugin)
                .sortedByDescending { it.priority }
    }

    fun unregisterBubbleAccessory(id: String) {
        bubbleAccessories = bubbleAccessories.filterNot { it.id == id }
    }

    fun bubbleAccessoriesFor(
        message: ChatMessageEntity,
        payload: ChatRichPayload?,
    ): List<ChatBubbleAccessoryPlugin> = bubbleAccessories.filter { it.appliesTo(message, payload) }

    fun registerCardRenderer(renderer: ChatMiniAppCardRenderer) {
        cardRenderersByAppId = cardRenderersByAppId + (renderer.appId to renderer)
    }

    fun unregisterCardRenderer(appId: String) {
        cardRenderersByAppId = cardRenderersByAppId - appId
    }

    /** O(1) lookup used during LazyColumn composition. */
    fun cardRendererFor(appId: String): ChatMiniAppCardRenderer? = cardRenderersByAppId[appId]

    fun registerStandaloneScreen(screen: MiniAppScreenContribution) {
        standaloneScreensByAppId = standaloneScreensByAppId + (screen.appId to screen)
    }

    fun unregisterStandaloneScreen(appId: String) {
        standaloneScreensByAppId = standaloneScreensByAppId - appId
    }

    fun standaloneScreenFor(appId: String): MiniAppScreenContribution? = standaloneScreensByAppId[appId]

    fun clearAll() {
        attachmentSources = emptyList()
        messageActions = emptyList()
        bubbleAccessories = emptyList()
        cardRenderersByAppId = emptyMap()
        standaloneScreensByAppId = emptyMap()
    }
}
