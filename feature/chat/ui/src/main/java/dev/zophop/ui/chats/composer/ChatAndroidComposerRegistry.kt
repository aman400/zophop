package dev.zophop.ui.chats.composer

import androidx.compose.foundation.text.input.TextFieldState
import dev.zophop.core.ui.chat.composer.ChatComposerRegistry
import dev.zophop.core.ui.chat.composer.ComposerPreviewMode
import dev.zophop.core.ui.chat.composer.ComposerSubmission
import dev.zophop.core.ui.chat.composer.StickerPackProvider
import dev.zophop.data.ChatMarkdownFormat
import dev.zophop.ui.chats.ChatEmojiPickerReuseHolder
import dev.zophop.ui.chats.ChatMentionCandidate
import dev.zophop.ui.chats.ChatWindowPalette

/**
 * Default Android factory building a [ChatComposerRegistry] pre-wired with all standard plugins.
 * Mirrors [dev.zophop.ui.chats.widgets.ChatAndroidWidgetRegistry].
 */
internal object ChatAndroidComposerRegistry {
    fun create(
        draftTextState: TextFieldState,
        palette: ChatWindowPalette,
        emojiReuseHolder: ChatEmojiPickerReuseHolder,
        stickerPackProvider: StickerPackProvider,
        voiceBindings: VoiceComposerBindings,
        mentionCandidates: List<ChatMentionCandidate>,
        previewMode: ComposerPreviewMode = ComposerPreviewMode.LIVE_STRIP,
        onApplyMarkdownFormat: (ChatMarkdownFormat) -> Unit,
        onOpenAttachmentPicker: () -> Unit,
        onOpenQuickCamera: () -> Unit,
        onSendClick: () -> Unit,
        onSubmit: (ComposerSubmission) -> Unit,
    ): ChatComposerRegistry =
        ChatComposerRegistry(
            bannerProviders =
                listOf(
                    EditBannerProvider,
                    ReplyBannerProvider,
                    ProcessingBannerProvider,
                ),
            modePlugins =
                listOf(
                    VoiceComposerModePlugin(bindings = voiceBindings, palette = palette),
                ),
            panelPlugins =
                listOf(
                    EmojiPanelPlugin(reuseHolder = emojiReuseHolder),
                    StickerPanelPlugin(provider = stickerPackProvider, onSubmit = onSubmit),
                ),
            trayPlugins =
                listOf(
                    MarkdownTrayPlugin(onApplyFormat = onApplyMarkdownFormat),
                ),
            previewPlugins =
                listOf(
                    MarkdownPreviewPlugin(mode = previewMode),
                ),
            suggestionPlugins =
                listOf(
                    MentionSuggestionPlugin(draftTextState = draftTextState, candidates = mentionCandidates),
                ),
            toolbarActions =
                listOf(
                    EmojiToggleToolbarAction,
                    FormattingToolbarAction,
                    AttachmentToolbarAction(onOpenAttachmentPicker = onOpenAttachmentPicker),
                    CameraToolbarAction(onOpenQuickCamera = onOpenQuickCamera),
                ),
            primaryActions =
                listOf(
                    MicPrimaryAction(bindings = voiceBindings),
                    SendOrSavePrimaryAction(onSendClick = onSendClick),
                ),
            textPlugins =
                listOf(
                    MarkdownTextPlugin(onApplyFormat = onApplyMarkdownFormat),
                ),
            contentIntakes =
                listOf(
                    KeyboardRichContentIntake,
                ),
        )
}
