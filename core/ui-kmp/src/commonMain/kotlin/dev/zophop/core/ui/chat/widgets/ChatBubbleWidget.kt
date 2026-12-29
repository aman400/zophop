package dev.zophop.core.ui.chat.widgets

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatRichPayload

/**
 * Capability gate checked by the bubble shell before rendering a [ChatBubbleWidget].
 */
enum class ChatWidgetCapability {
    MEDIA_SYNC,
    LOCATION_VIEW,
}

/**
 * Shared media/file gallery category advertised by a widget's [ChatWidgetSpec].
 */
enum class ChatGalleryCategory {
    PHOTO,
    VIDEO,
    FILE,
    AUDIO,
}

/**
 * Immutable visual tokens passed from the bubble shell into [ChatBubbleWidget.Content].
 */
@Immutable
data class ChatBubbleStyle(
    val bubbleColor: Color,
    val textColor: Color,
    val metaColor: Color,
    val linkColor: Color,
    val accentColor: Color,
    val isOutgoing: Boolean,
    val isDark: Boolean,
    val highlightQuery: String = "",
    val hasActiveSelection: Boolean = false,
    val isTextSelectionActive: Boolean = false,
)

/**
 * Base contract for self-contained chat bubble widgets.
 *
 * Concrete widgets should be `@Immutable data class`es so Compose can skip unchanged rows
 * during timeline updates and scroll recycling.
 */
@Stable
interface ChatBubbleWidget {
    val message: ChatMessageEntity

    /** Used by `LazyColumn` `contentType` for per-widget-type slot recycling. */
    val contentType: Any get() = this::class

    /** Optional capability gate enforced by the outer shell. */
    val requiredCapability: ChatWidgetCapability? get() = null

    /** Whether the outer shell may inline the timestamp/status footer inside text layout. */
    val supportsInlineFooter: Boolean get() = false

    /** Whether link preview cards may render below this widget. */
    val supportsLinkPreview: Boolean get() = false

    /** Whether contextual action chips may render below this widget. */
    val supportsContextualActions: Boolean get() = true

    @Composable
    fun Content(
        style: ChatBubbleStyle,
        inlineFooter: (@Composable () -> Unit)?,
        modifier: Modifier = Modifier,
    )
}

/**
 * Trait for media widgets that render their own in-bubble transfer progress/pause/retry overlay.
 */
interface TransferableWidget : ChatBubbleWidget {
    val handlesOwnTransferOverlay: Boolean get() = true
}

/**
 * Trait for widgets that maintain caches (e.g., entity detection, contextual actions)
 * that can be prewarmed off the critical scroll path.
 */
interface PrewarmableWidget : ChatBubbleWidget {
    fun prewarm()
}

/**
 * Declarative metadata for non-timeline surfaces (reply quotes, thread list, search, media tabs).
 */
@Immutable
data class ChatWidgetSpec(
    val galleryCategory: ChatGalleryCategory? = null,
    val formatPreview: (ChatMessageEntity, ChatRichPayload?) -> String = { msg, _ -> msg.body },
    val searchableText: (ChatMessageEntity, ChatRichPayload?) -> String = { msg, _ -> msg.body },
)

/**
 * Factory evaluated in priority order by [ChatBubbleWidgetRegistry].
 */
fun interface ChatBubbleWidgetFactory {
    fun create(
        message: ChatMessageEntity,
        payload: ChatRichPayload?,
    ): ChatBubbleWidget?
}

/**
 * Priority-ordered registry that resolves a message into its self-contained [ChatBubbleWidget].
 */
@Stable
class ChatBubbleWidgetRegistry(
    private val factories: List<ChatBubbleWidgetFactory>,
    private val fallbackFactory: ChatBubbleWidgetFactory,
) {
    fun resolve(
        message: ChatMessageEntity,
        payload: ChatRichPayload? = parseChatPayloadCached(message.payloadJson),
    ): ChatBubbleWidget {
        for (factory in factories) {
            factory.create(message, payload)?.let { return it }
        }
        return fallbackFactory.create(message, payload)
            ?: error("Fallback ChatBubbleWidgetFactory returned null for message ${message.id}")
    }
}
