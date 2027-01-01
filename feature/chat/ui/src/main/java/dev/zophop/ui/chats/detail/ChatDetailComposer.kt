package dev.zophop.ui.chats.detail

import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.SoftwareKeyboardController
import dev.zophop.core.ui.chat.composer.ChatComposerCapabilities
import dev.zophop.core.ui.chat.composer.ChatComposerShell
import dev.zophop.core.ui.chat.composer.ChatComposerState
import dev.zophop.core.ui.chat.composer.ChatComposerSubmissionHost
import dev.zophop.core.ui.chat.composer.ComposerCapability
import dev.zophop.core.ui.chat.composer.ComposerPreviewMode
import dev.zophop.core.ui.chat.composer.ComposerProcessingStatus
import dev.zophop.core.ui.chat.composer.ComposerSubmission
import dev.zophop.core.ui.chat.composer.InMemoryStickerPackProvider
import dev.zophop.core.ui.chat.composer.StickerItem
import dev.zophop.core.ui.chat.composer.StickerPackProvider
import dev.zophop.data.ChatMarkdownFormat
import dev.zophop.data.ChatMarkdownFormatter
import dev.zophop.data.ChatMessageEntity
import dev.zophop.ui.chats.ChatAudioPlayerController
import dev.zophop.ui.chats.ChatAudioRecorder
import dev.zophop.ui.chats.ChatEmojiPickerReuseHolder
import dev.zophop.ui.chats.ChatMentionCandidate
import dev.zophop.ui.chats.ChatWindowPalette
import dev.zophop.ui.chats.VoiceRecordUiMode
import dev.zophop.ui.chats.composer.AndroidComposerTextEditor
import dev.zophop.ui.chats.composer.ChatAndroidComposerRegistry
import dev.zophop.ui.chats.composer.ChatMarkdownEnterInputTransformation
import dev.zophop.ui.chats.composer.ChatMarkdownOutputTransformation
import dev.zophop.ui.chats.composer.ComposerImeTrackerEffect
import dev.zophop.ui.chats.composer.ComposerTypingSignalEffect
import dev.zophop.ui.chats.composer.TextFieldStateDraftPort
import dev.zophop.ui.chats.composer.VoiceComposerBindings
import dev.zophop.ui.chats.composer.rememberRichContentReceiveListener
import dev.zophop.ui.chats.composer.toComposerStyle

/**
 * Unified, interface-driven Android chat composer host.
 *
 * Delegates layout, animation, panel/IME coordination, integrated Edit/Reply/Processing headers,
 * collapsible live markdown preview strip, format tray, and Emoji/Stickers tabs to
 * [ChatComposerShell] and [ChatAndroidComposerRegistry].
 */
@OptIn(ExperimentalFoundationApi::class)
@Suppress("LongParameterList")
@Composable
internal fun ChatDetailComposerHost(
    chatId: String,
    palette: ChatWindowPalette,
    isDark: Boolean,
    replyTargetMessage: ChatMessageEntity?,
    editingTargetMessage: ChatMessageEntity? = null,
    processingStatus: ComposerProcessingStatus? = null,
    isEmojiKeyboardOpen: Boolean,
    voiceRecordMode: VoiceRecordUiMode,
    canSendRichMessage: Boolean,
    enterToSend: Boolean = false,
    hasPausedPreview: Boolean,
    audioRecorder: ChatAudioRecorder,
    audioPlayerController: ChatAudioPlayerController,
    keyboardController: SoftwareKeyboardController?,
    onSendTypingSignal: ((Boolean) -> Unit)?,
    onDismissReply: () -> Unit,
    onDismissEdit: () -> Unit = {},
    onConfirmEdit: (ChatMessageEntity, String) -> Unit = { _, _ -> },
    onEmojiKeyboardOpenChange: (Boolean) -> Unit,
    onOpenAttachmentPicker: () -> Unit,
    onOpenQuickCamera: () -> Unit,
    onReceiveRichUris: ((uris: List<Uri>, fromKeyboard: Boolean, retainToken: Any?) -> Unit)? = null,
    onSendSticker: ((StickerItem, ChatMessageEntity?) -> Unit)? = null,
    stickerPackProvider: StickerPackProvider? = null,
    onSendTextMessage: (String, ChatMessageEntity?) -> Unit,
    onStartVoiceRecording: () -> Boolean,
    onCancelVoiceRecording: () -> Unit,
    onLockVoiceRecording: () -> Unit,
    onReleaseVoiceRecording: () -> Unit,
    onClickLockVoiceRecording: () -> Unit,
    onDeleteLockedRecording: () -> Unit,
    onToggleLockedPauseResume: () -> Unit,
    onToggleDraftPreview: () -> Unit,
    onSeekDraftPreview: (Float) -> Unit,
    onSendLockedRecording: () -> Unit,
    mentionCandidates: List<ChatMentionCandidate> = emptyList(),
    previewMode: ComposerPreviewMode = ComposerPreviewMode.LIVE_STRIP,
) {
    val draftTextState =
        rememberSaveable(chatId, saver = TextFieldState.Saver) {
            TextFieldState(initialText = dev.zophop.ui.chats.ChatComposerSessionStore.getDraftText(chatId))
        }
    LaunchedEffect(chatId, draftTextState) {
        androidx.compose.runtime.snapshotFlow { draftTextState.text.toString() }.collect { text ->
            dev.zophop.ui.chats.ChatComposerSessionStore.setDraftText(chatId, text)
        }
    }
    val draftPort = remember(draftTextState) { TextFieldStateDraftPort(draftTextState) }
    val composerFocusRequester = remember(chatId) { FocusRequester() }
    val emojiPickerReuseHolder = remember { ChatEmojiPickerReuseHolder() }
    val resolvedStickerProvider = remember(stickerPackProvider) { stickerPackProvider ?: InMemoryStickerPackProvider() }

    val latestKeyboardController by rememberUpdatedState(keyboardController)
    val latestOnEmojiOpenChange by rememberUpdatedState(onEmojiKeyboardOpenChange)
    val latestOnDismissReply by rememberUpdatedState(onDismissReply)
    val latestOnDismissEdit by rememberUpdatedState(onDismissEdit)
    val latestOnSendText by rememberUpdatedState(onSendTextMessage)
    val latestOnConfirmEdit by rememberUpdatedState(onConfirmEdit)
    val latestOnSendSticker by rememberUpdatedState(onSendSticker)
    val latestOnSendTypingSignal by rememberUpdatedState(onSendTypingSignal)
    val latestOnReceiveRichUris by rememberUpdatedState(onReceiveRichUris)

    val composerState =
        remember(chatId, draftPort, previewMode) {
            ChatComposerState(
                draft = draftPort,
                previewMode = previewMode,
                onRequestFocus = { composerFocusRequester.requestFocus() },
                onRequestKeyboardShow = { latestKeyboardController?.show() },
                onRequestKeyboardHide = { latestKeyboardController?.hide() },
                onPanelVisibilityChanged = { panelId ->
                    latestOnEmojiOpenChange(panelId != null)
                },
                onReplyDismissed = { latestOnDismissReply() },
                onEditDismissed = { latestOnDismissEdit() },
            )
        }

    // Keep external screen state synchronized with composerState
    LaunchedEffect(replyTargetMessage) {
        composerState.syncReplyTarget(replyTargetMessage)
    }
    LaunchedEffect(editingTargetMessage?.id) {
        composerState.syncEditingTarget(editingTargetMessage)
    }
    LaunchedEffect(processingStatus) {
        composerState.syncProcessingStatus(processingStatus)
    }
    LaunchedEffect(isEmojiKeyboardOpen) {
        if (isEmojiKeyboardOpen && composerState.activePanelId == null) {
            composerState.openPanel(ChatComposerState.PANEL_EMOJI)
        } else if (!isEmojiKeyboardOpen && composerState.activePanelId != null) {
            composerState.closePanel()
        }
    }

    ComposerImeTrackerEffect(composerState)
    ComposerTypingSignalEffect(
        chatId = chatId,
        enabled = onSendTypingSignal != null,
        draftTextState = draftTextState,
        onSendTypingSignal = { isTyping -> latestOnSendTypingSignal?.invoke(isTyping) },
    )

    DisposableEffect(emojiPickerReuseHolder) {
        onDispose { emojiPickerReuseHolder.clear() }
    }

    val handleSubmission: (ComposerSubmission) -> Unit =
        remember {
            { submission ->
                when (submission) {
                    is ComposerSubmission.Text ->
                        latestOnSendText(submission.body, submission.replyTo)
                    is ComposerSubmission.Edit ->
                        latestOnConfirmEdit(submission.target, submission.newBody)
                    is ComposerSubmission.Sticker ->
                        latestOnSendSticker?.invoke(submission.sticker, submission.replyTo)
                    is ComposerSubmission.RichContent -> Unit
                }
            }
        }

    val applyComposerFormat: (ChatMarkdownFormat) -> Unit =
        remember(draftPort, composerState) {
            { format ->
                val edit =
                    ChatMarkdownFormatter.applyFormat(
                        text = draftPort.text.toString(),
                        selectionStart = draftPort.selectionStart,
                        selectionEnd = draftPort.selectionEnd,
                        format = format,
                    )
                draftPort.replaceAll(edit.text, edit.selectionStart, edit.selectionEnd)
                composerState.requestFocus()
            }
        }

    val onSendClick: () -> Unit =
        remember(composerState, handleSubmission) {
            {
                composerState.submitText(handleSubmission)
                Unit
            }
        }

    val voiceBindings =
        VoiceComposerBindings(
            mode = voiceRecordMode,
            hasPausedPreview = hasPausedPreview,
            audioRecorder = audioRecorder,
            audioPlayerController = audioPlayerController,
            onStartRecording = onStartVoiceRecording,
            onCancelRecording = onCancelVoiceRecording,
            onLockRecording = onLockVoiceRecording,
            onReleaseRecording = onReleaseVoiceRecording,
            onClickLockRecording = onClickLockVoiceRecording,
            onDeleteLockedRecording = onDeleteLockedRecording,
            onToggleLockedPauseResume = onToggleLockedPauseResume,
            onToggleDraftPreview = onToggleDraftPreview,
            onSeekDraftPreview = onSeekDraftPreview,
            onSendLockedRecording = onSendLockedRecording,
        )

    val capabilities =
        remember(canSendRichMessage, enterToSend, mentionCandidates.isNotEmpty()) {
            val allowed = buildSet {
                add(ComposerCapability.EDIT_MESSAGE)
                add(ComposerCapability.REPLY_MESSAGE)
                add(ComposerCapability.MARKDOWN_FORMATTING)
                add(ComposerCapability.MARKDOWN_PREVIEW)
                if (canSendRichMessage) {
                    add(ComposerCapability.RICH_MEDIA)
                    add(ComposerCapability.VOICE_RECORDING)
                    add(ComposerCapability.STICKERS)
                }
                if (mentionCandidates.isNotEmpty()) {
                    add(ComposerCapability.MENTIONS)
                }
            }
            ChatComposerCapabilities(allowed = allowed, enterToSend = enterToSend)
        }

    val style = remember(palette, isDark) { palette.toComposerStyle(isDark) }

    val registry =
        remember(
            draftTextState,
            palette,
            emojiPickerReuseHolder,
            resolvedStickerProvider,
            voiceBindings,
            mentionCandidates,
            previewMode,
        ) {
            ChatAndroidComposerRegistry.create(
                draftTextState = draftTextState,
                palette = palette,
                emojiReuseHolder = emojiPickerReuseHolder,
                stickerPackProvider = resolvedStickerProvider,
                voiceBindings = voiceBindings,
                mentionCandidates = mentionCandidates,
                previewMode = previewMode,
                onApplyMarkdownFormat = applyComposerFormat,
                onOpenAttachmentPicker = onOpenAttachmentPicker,
                onOpenQuickCamera = onOpenQuickCamera,
                onSendClick = onSendClick,
                onSubmit = handleSubmission,
            )
        }

    val receiveContentListener =
        rememberRichContentReceiveListener(
            canSendRichMessage = canSendRichMessage,
            onReceiveRichUris = { receivedUris, fromKeyboard, retainToken ->
                latestOnReceiveRichUris?.invoke(receivedUris, fromKeyboard, retainToken)
            },
        )

    val markdownOutputTransformation =
        remember(style.metaColor, style.accentColor) {
            ChatMarkdownOutputTransformation(
                markerColor = style.metaColor.copy(alpha = 0.5f),
                accentColor = style.accentColor,
                codeBackgroundColor = style.accentColor.copy(alpha = 0.14f),
            )
        }
    val markdownEnterTransformation = remember { ChatMarkdownEnterInputTransformation() }

    val submissionHost =
        remember(handleSubmission, onSendTypingSignal) {
            ChatComposerSubmissionHost(
                onSubmit = handleSubmission,
                onTypingChanged = onSendTypingSignal?.let { cb -> { isTyping -> cb(isTyping) } },
            )
        }

    ChatComposerShell(
        state = composerState,
        registry = registry,
        style = style,
        capabilities = capabilities,
        submissionHost = submissionHost,
        useImeMatchedPanelContainer = true,
        editorSlot = { editorModifier ->
            AndroidComposerTextEditor(
                textFieldState = draftTextState,
                state = composerState,
                style = style,
                focusRequester = composerFocusRequester,
                enterToSend = enterToSend,
                inputTransformation = markdownEnterTransformation,
                outputTransformation = markdownOutputTransformation,
                textPlugins = registry.allowedTextPlugins(capabilities),
                receiveContentListener = receiveContentListener,
                onApplyMarkdownFormat = applyComposerFormat,
                onSendClick = onSendClick,
                modifier = editorModifier,
            )
        },
        modifier =
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing
                        .exclude(WindowInsets.ime)
                        .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                ),
    )
}
