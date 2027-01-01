package dev.zophop.ui.chats.widgets

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import dev.zophop.core.ui.chat.widgets.ChatBubbleStyle
import dev.zophop.core.ui.chat.widgets.ChatBubbleWidget
import dev.zophop.core.ui.chat.widgets.LocalChatBubbleInteractions
import dev.zophop.core.ui.chat.widgets.PrewarmableWidget
import dev.zophop.data.ChatMessageEntity
import dev.zophop.domain.engine.executors.ChatContextualActionEngine
import dev.zophop.ui.chats.ChatDetectedEntity
import dev.zophop.ui.chats.ChatLinkPreviewCard
import dev.zophop.ui.chats.WorkflowSourceVisual
import dev.zophop.ui.chats.analyzeEmojiOnlyMessage
import dev.zophop.ui.chats.detail.DeletedMessageBubbleContent
import dev.zophop.ui.chats.detail.MessageBubbleBodyText
import dev.zophop.ui.chats.detail.WorkflowInnerMessageBubble
import dev.zophop.ui.chats.detail.buildContextualActionCacheKey
import dev.zophop.ui.chats.detail.contextualActionsCache
import dev.zophop.ui.chats.detail.rememberChatLinkPreview
import dev.zophop.ui.chats.detectChatEntities
import dev.zophop.ui.chats.getCachedChatEntities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun rememberWidgetDetectedEntities(message: ChatMessageEntity): List<ChatDetectedEntity> {
    val cachedEntities =
        remember(message.id, message.isDeleted, message.body) {
            if (message.isDeleted || message.body.isBlank()) {
                emptyList()
            } else {
                // O(1) cache lookup only during composition; never run regexes on the main thread while scrolling.
                getCachedChatEntities(message.body)
            }
        }
    val detectedEntities by
        produceState(
            initialValue = cachedEntities ?: emptyList(),
            key1 = message.id,
            key2 = message.isDeleted,
            key3 = message.body,
        ) {
            value =
                when {
                    message.isDeleted || message.body.isBlank() -> emptyList()
                    cachedEntities != null -> cachedEntities
                    else -> withContext(Dispatchers.Default) { detectChatEntities(message.body) }
                }
        }
    return detectedEntities
}

internal fun prewarmTextMessageCaches(
    message: ChatMessageEntity,
    enableContextualActions: Boolean = true,
) {
    if (message.isDeleted || message.body.isBlank()) return
    if (getCachedChatEntities(message.body) == null) {
        detectChatEntities(message.body)
    }
    if (!enableContextualActions) return
    val cacheKey = buildContextualActionCacheKey(message)
    val alreadyCached = synchronized(contextualActionsCache) { contextualActionsCache.get(cacheKey) != null }
    if (!alreadyCached) {
        val fast =
            ChatContextualActionEngine.extractFastActions(
                body = message.body,
                sender = message.sender,
                topic = message.topic,
                workflowName = message.workflowName,
                direction = message.direction,
            )
        if (!ChatContextualActionEngine.mayNeedOsClassifier(message.body, fast)) {
            synchronized(contextualActionsCache) {
                contextualActionsCache.put(cacheKey, fast)
            }
        }
    }
}

@Immutable
data class DeletedBubbleWidget(
    override val message: ChatMessageEntity,
) : ChatBubbleWidget {
    override val supportsInlineFooter: Boolean get() = true
    override val supportsContextualActions: Boolean get() = false

    @Composable
    override fun Content(
        style: ChatBubbleStyle,
        inlineFooter: (@Composable () -> Unit)?,
        modifier: Modifier,
    ) {
        DeletedMessageBubbleContent(
            isOutgoing = style.isOutgoing,
            metaColor = style.metaColor,
            inlineFooter = inlineFooter,
        )
    }
}

@Composable
internal fun WidgetLinkPreviewCard(
    preview: dev.zophop.ui.chats.ChatLinkPreview?,
    style: ChatBubbleStyle,
) {
    if (preview == null) return
    val interactions = LocalChatBubbleInteractions.current
    ChatLinkPreviewCard(
        preview = preview,
        isOutgoing = style.isOutgoing,
        isDark = style.isDark,
        textColor = style.textColor,
        metaColor = style.metaColor,
        isInteractionEnabled = !style.isTextSelectionActive,
        onClick = {
            if (style.hasActiveSelection) {
                interactions.onBubbleClick()
            } else {
                interactions.onOpenPreviewUrl(preview.url)
            }
        },
        onLongClick = interactions.onBubbleLongClick,
    )
}

@Immutable
internal data class WorkflowBubbleWidget(
    override val message: ChatMessageEntity,
    val sourceVisual: WorkflowSourceVisual,
) : PrewarmableWidget {
    override val supportsLinkPreview: Boolean get() = true

    override fun prewarm() {
        prewarmTextMessageCaches(message)
    }

    @Composable
    override fun Content(
        style: ChatBubbleStyle,
        inlineFooter: (@Composable () -> Unit)?,
        modifier: Modifier,
    ) {
        val entityHost = LocalChatEntityHost.current
        val context = LocalContext.current
        val detectedEntities = rememberWidgetDetectedEntities(message)
        val linkPreview =
            rememberChatLinkPreview(
                detectedEntities = detectedEntities,
                linkPreviewFetcher = entityHost.linkPreviewFetcher,
                context = context,
            )

        WorkflowInnerMessageBubble(
            message = message,
            sourceVisual = sourceVisual,
            detectedEntities = detectedEntities,
            highlightQuery = style.highlightQuery,
            highlightColor = style.accentColor,
            bubbleColor = style.bubbleColor,
            linkColor = style.linkColor,
            isOutgoing = style.isOutgoing,
            isDark = style.isDark,
            isTextSelectionActive = style.isTextSelectionActive,
            onEntityClick = entityHost.onEntityClick,
        )
        WidgetLinkPreviewCard(preview = linkPreview, style = style)
    }
}

@Immutable
data class MarkdownChecklistBubbleWidget(
    override val message: ChatMessageEntity,
) : PrewarmableWidget {
    override val supportsLinkPreview: Boolean get() = true

    override fun prewarm() {
        prewarmTextMessageCaches(message)
    }

    @Composable
    override fun Content(
        style: ChatBubbleStyle,
        inlineFooter: (@Composable () -> Unit)?,
        modifier: Modifier,
    ) {
        val entityHost = LocalChatEntityHost.current
        val context = LocalContext.current
        val detectedEntities = rememberWidgetDetectedEntities(message)
        val linkPreview =
            rememberChatLinkPreview(
                detectedEntities = detectedEntities,
                linkPreviewFetcher = entityHost.linkPreviewFetcher,
                context = context,
            )

        WidgetLinkPreviewCard(preview = linkPreview, style = style)
        MessageBubbleBodyText(
            messageId = message.id,
            body = message.body,
            detectedEntities = detectedEntities,
            highlightQuery = style.highlightQuery,
            highlightColor = style.accentColor,
            textColor = style.textColor,
            linkColor = style.linkColor,
            isTextSelectionActive = style.isTextSelectionActive,
            emojiOnlyStyle = null,
            inlineFooter = inlineFooter,
            onEntityClick = entityHost.onEntityClick,
        )
    }
}

@Immutable
data class TextBubbleWidget(
    override val message: ChatMessageEntity,
) : PrewarmableWidget {
    override val supportsInlineFooter: Boolean get() = true
    override val supportsLinkPreview: Boolean get() = true

    override fun prewarm() {
        prewarmTextMessageCaches(message)
    }

    @Composable
    override fun Content(
        style: ChatBubbleStyle,
        inlineFooter: (@Composable () -> Unit)?,
        modifier: Modifier,
    ) {
        val entityHost = LocalChatEntityHost.current
        val context = LocalContext.current
        val detectedEntities = rememberWidgetDetectedEntities(message)
        val linkPreview =
            rememberChatLinkPreview(
                detectedEntities = detectedEntities,
                linkPreviewFetcher = entityHost.linkPreviewFetcher,
                context = context,
            )
        val emojiOnlyStyle =
            remember(message.body, linkPreview) {
                if (linkPreview == null) analyzeEmojiOnlyMessage(message.body) else null
            }

        WidgetLinkPreviewCard(preview = linkPreview, style = style)
        MessageBubbleBodyText(
            messageId = message.id,
            body = message.body,
            detectedEntities = detectedEntities,
            highlightQuery = style.highlightQuery,
            highlightColor = style.accentColor,
            textColor = style.textColor,
            linkColor = style.linkColor,
            isTextSelectionActive = style.isTextSelectionActive,
            emojiOnlyStyle = emojiOnlyStyle,
            inlineFooter = inlineFooter,
            onEntityClick = entityHost.onEntityClick,
        )
    }
}
