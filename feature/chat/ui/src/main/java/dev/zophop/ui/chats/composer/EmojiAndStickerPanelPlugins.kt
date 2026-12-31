package dev.zophop.ui.chats.composer

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.StickyNote2
import androidx.compose.material.icons.automirrored.outlined.StickyNote2
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import dev.zophop.core.ui.chat.composer.ChatComposerState
import dev.zophop.core.ui.chat.composer.ChatComposerStickerTray
import dev.zophop.core.ui.chat.composer.ChatComposerStyle
import dev.zophop.core.ui.chat.composer.ComposerActionSlot
import dev.zophop.core.ui.chat.composer.ComposerCapability
import dev.zophop.core.ui.chat.composer.ComposerPanelPlugin
import dev.zophop.core.ui.chat.composer.ComposerSubmission
import dev.zophop.core.ui.chat.composer.ComposerToolbarAction
import dev.zophop.core.ui.chat.composer.StickerPackProvider
import dev.zophop.ui.chats.ChatEmojiPickerReuseHolder
import dev.zophop.ui.chats.ChatEmojiPickerView

internal class EmojiPanelPlugin(
    private val reuseHolder: ChatEmojiPickerReuseHolder,
) : ComposerPanelPlugin {
    override val id: String = ChatComposerState.PANEL_EMOJI
    override val tabGroup: String = ChatComposerState.TAB_GROUP_MEDIA_INPUT
    override val tabLabel: String = "Emoji"
    override val icon: ImageVector = Icons.Outlined.EmojiEmotions
    override val activeIcon: ImageVector = Icons.Filled.EmojiEmotions
    override val testTag: String = "chat_emoji_keyboard_panel"
    override val priority: Int = 100

    @Composable
    override fun HeaderActions(
        state: ChatComposerState,
        style: ChatComposerStyle,
    ) {
        val canDelete = state.draft.isNotEmpty
        IconButton(
            onClick = { state.switchToKeyboard() },
            modifier = Modifier.size(36.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Keyboard,
                contentDescription = "Open keyboard",
                tint = style.metaColor,
                modifier = Modifier.size(20.dp),
            )
        }
        IconButton(
            onClick = { state.draft.deletePreviousGrapheme() },
            enabled = canDelete,
            modifier = Modifier.size(36.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Backspace,
                contentDescription = "Delete emoji or character",
                tint = if (canDelete) style.textColor else style.metaColor.copy(alpha = 0.4f),
                modifier = Modifier.size(20.dp),
            )
        }
    }

    @Composable
    override fun Content(
        state: ChatComposerState,
        style: ChatComposerStyle,
        modifier: Modifier,
    ) {
        ChatEmojiPickerView(
            isDark = style.isDark,
            onEmojiPicked = { emoji -> state.draft.insertAtCursor(emoji) },
            reuseHolder = reuseHolder,
            modifier = modifier.fillMaxSize(),
        )
    }
}

internal class StickerPanelPlugin(
    private val provider: StickerPackProvider,
    private val onSubmit: (ComposerSubmission) -> Unit,
) : ComposerPanelPlugin {
    override val id: String = ChatComposerState.PANEL_STICKERS
    override val requiredCapability: ComposerCapability = ComposerCapability.STICKERS
    override val tabGroup: String = ChatComposerState.TAB_GROUP_MEDIA_INPUT
    override val tabLabel: String = "Stickers"
    override val icon: ImageVector = Icons.AutoMirrored.Outlined.StickyNote2
    override val activeIcon: ImageVector = Icons.AutoMirrored.Filled.StickyNote2
    override val testTag: String = "chat_sticker_keyboard_panel"
    override val priority: Int = 90

    @Composable
    override fun HeaderActions(
        state: ChatComposerState,
        style: ChatComposerStyle,
    ) {
        IconButton(
            onClick = { state.switchToKeyboard() },
            modifier = Modifier.size(36.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Keyboard,
                contentDescription = "Open keyboard",
                tint = style.metaColor,
                modifier = Modifier.size(20.dp),
            )
        }
    }

    @Composable
    override fun Content(
        state: ChatComposerState,
        style: ChatComposerStyle,
        modifier: Modifier,
    ) {
        ChatComposerStickerTray(
            provider = provider,
            style = style,
            onStickerSelected = { sticker -> state.submitSticker(sticker, onSubmit) },
            modifier = modifier.fillMaxSize(),
        )
    }
}

internal object EmojiToggleToolbarAction : ComposerToolbarAction {
    override val id: String = "toggle_emoji"
    override val slot: ComposerActionSlot = ComposerActionSlot.LEADING
    override val priority: Int = 100

    @Composable
    override fun Content(
        state: ChatComposerState,
        style: ChatComposerStyle,
        modifier: Modifier,
    ) {
        val isPanelOpen =
            state.activePanelId == ChatComposerState.PANEL_EMOJI ||
                state.activePanelId == ChatComposerState.PANEL_STICKERS
        IconButton(
            onClick = {
                if (isPanelOpen) {
                    state.switchToKeyboard()
                } else {
                    state.openPanel(ChatComposerState.PANEL_EMOJI)
                }
            },
            modifier =
                modifier
                    .padding(start = 2.dp)
                    .size(40.dp),
        ) {
            Icon(
                imageVector =
                    if (isPanelOpen) {
                        Icons.Default.Keyboard
                    } else {
                        Icons.Outlined.EmojiEmotions
                    },
                contentDescription =
                    if (isPanelOpen) {
                        "Switch to keyboard"
                    } else {
                        "Open emoji picker"
                    },
                tint = if (isPanelOpen) style.accentColor else style.metaColor,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}
