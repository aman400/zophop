package dev.zophop.ui.chats.detail

import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.content.ReceiveContentListener
import androidx.compose.foundation.content.TransferableContent
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.contextmenu.builder.item
import androidx.compose.foundation.text.contextmenu.modifier.appendTextContextMenuComponents
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material.icons.filled.FormatListBulleted
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.FormatStrikethrough
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.TextFormat
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.data.ChatMarkdownEditorRole
import dev.zophop.data.ChatMarkdownEditorSpan
import dev.zophop.data.ChatMarkdownFormat
import dev.zophop.data.ChatMarkdownFormatter
import dev.zophop.data.ChatMarkdownParser
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.PeerProfileImageStore
import dev.zophop.ui.chats.ChatAudioPlayerController
import dev.zophop.ui.chats.ChatAudioRecorder
import dev.zophop.ui.chats.ChatComposerReplyBanner
import dev.zophop.ui.chats.ChatEmojiPickerReuseHolder
import dev.zophop.ui.chats.ChatEmojiPickerView
import dev.zophop.ui.chats.ChatMentionCandidate
import dev.zophop.ui.chats.ChatVoiceLockedComposerBarHost
import dev.zophop.ui.chats.ChatVoiceRecordingHoldBarHost
import dev.zophop.ui.chats.ChatWindowPalette
import dev.zophop.ui.chats.VoiceRecordUiMode
import dev.zophop.ui.chats.applyMentionSelection
import dev.zophop.ui.chats.buildChatMessageAnnotatedText
import dev.zophop.ui.chats.deleteGraphemeFromState
import dev.zophop.ui.chats.extractActiveMentionToken
import dev.zophop.ui.chats.filterMentionCandidates
import dev.zophop.ui.chats.insertTextIntoState
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Suppress("LongParameterList")
@Composable
internal fun ChatDetailComposerHost(
    chatId: String,
    palette: ChatWindowPalette,
    isDark: Boolean,
    replyTargetMessage: ChatMessageEntity?,
    editingTargetMessage: ChatMessageEntity? = null,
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
) {
    val draftTextState =
        rememberSaveable(chatId, saver = TextFieldState.Saver) {
            TextFieldState()
        }
    var showFormatBar by remember(chatId) { mutableStateOf(false) }
    var showMarkdownPreview by remember(chatId) { mutableStateOf(false) }
    val activeMentionToken by remember(draftTextState, mentionCandidates) {
        derivedStateOf {
            if (mentionCandidates.isEmpty()) {
                null
            } else {
                extractActiveMentionToken(draftTextState.text, draftTextState.selection.start)
            }
        }
    }
    val filteredMentions by remember(activeMentionToken, mentionCandidates) {
        derivedStateOf {
            val token = activeMentionToken ?: return@derivedStateOf emptyList()
            filterMentionCandidates(mentionCandidates, token.query)
        }
    }
    val composerFocusRequester = remember { FocusRequester() }
    LaunchedEffect(editingTargetMessage?.id) {
        val editing = editingTargetMessage
        if (editing != null) {
            draftTextState.setTextAndPlaceCursorAtEnd(editing.body)
            composerFocusRequester.requestFocus()
            keyboardController?.show()
        }
    }
    val holdCancelFraction = remember(chatId) { mutableFloatStateOf(0f) }
    val holdLockFraction = remember(chatId) { mutableFloatStateOf(0f) }
    val lastReplyTargetHolder = remember(chatId) { RefHolder<ChatMessageEntity?>(null) }
    val emojiPickerReuseHolder = remember { ChatEmojiPickerReuseHolder() }
    val currentOnSendTypingSignal by rememberUpdatedState(onSendTypingSignal)
    val currentOnReceiveRichUris by rememberUpdatedState(onReceiveRichUris)
    val receiveContentListener =
        rememberRichContentReceiveListener(
            canSendRichMessage = canSendRichMessage,
            onReceiveRichUris = { receivedUris, fromKeyboard, retainToken ->
                currentOnReceiveRichUris?.invoke(receivedUris, fromKeyboard, retainToken)
            },
        )

    DisposableEffect(emojiPickerReuseHolder) {
        onDispose {
            emojiPickerReuseHolder.clear()
        }
    }

    if (replyTargetMessage != null) {
        lastReplyTargetHolder.value = replyTargetMessage
    }

    TypingSignalEffect(
        chatId = chatId,
        enabled = onSendTypingSignal != null,
        draftTextState = draftTextState,
        onSendTypingSignal = { isTyping -> currentOnSendTypingSignal?.invoke(isTyping) },
    )

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(
                        WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal,
                    ),
                ),
    ) {
        ChatDetailComposerBanners(
            editingTargetMessage = editingTargetMessage,
            replyTargetMessage = replyTargetMessage,
            lastReplyTarget = lastReplyTargetHolder.value,
            palette = palette,
            onDismissEdit = {
                draftTextState.clearText()
                onDismissEdit()
            },
            onDismissReply = onDismissReply,
        )
        if (voiceRecordMode == VoiceRecordUiMode.LOCKED) {
            ChatVoiceLockedComposerBarHost(
                snapshotFlow = audioRecorder.snapshot,
                playbackStateFlow = audioPlayerController.playbackState,
                hasPausedPreview = hasPausedPreview,
                fieldBgColor = palette.composerFieldBg,
                accentColor = palette.accent,
                onAccentColor = palette.onAccent,
                textColor = palette.incomingText,
                metaColor = palette.incomingMeta,
                onDeleteRecording = onDeleteLockedRecording,
                onTogglePauseResume = onToggleLockedPauseResume,
                onToggleDraftPreview = onToggleDraftPreview,
                onSeekDraftPreview = onSeekDraftPreview,
                onSendRecording = onSendLockedRecording,
            )
        } else {
            Column(modifier = Modifier.fillMaxWidth()) {
                AnimatedVisibility(
                    visible = activeMentionToken != null && filteredMentions.isNotEmpty(),
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    MentionSuggestionBar(
                        candidates = filteredMentions,
                        palette = palette,
                        onSelect = { candidate ->
                            val token = activeMentionToken ?: return@MentionSuggestionBar
                            applyMentionSelection(draftTextState, token, candidate.username)
                        },
                    )
                }
                val applyComposerFormat: (ChatMarkdownFormat) -> Unit = { format ->
                    val edit =
                        ChatMarkdownFormatter.applyFormat(
                            text = draftTextState.text.toString(),
                            selectionStart = draftTextState.selection.start,
                            selectionEnd = draftTextState.selection.end,
                            format = format,
                        )
                    draftTextState.edit {
                        replace(0, length, edit.text)
                        selection = TextRange(edit.selectionStart, edit.selectionEnd)
                    }
                    showMarkdownPreview = false
                    composerFocusRequester.requestFocus()
                }
                Box(modifier = Modifier.fillMaxWidth()) {
                    WhatsAppReplyComposerBar(
                        palette = palette,
                        draftState = draftTextState,
                        receiveContentListener = receiveContentListener,
                        isEmojiKeyboardOpen = isEmojiKeyboardOpen,
                        isEditing = editingTargetMessage != null,
                        isFormatBarOpen = showFormatBar,
                        isPreviewOpen = showMarkdownPreview,
                        onTogglePreview = { showMarkdownPreview = !showMarkdownPreview },
                        onApplyMarkdownFormat = applyComposerFormat,
                        onToggleFormatBar = {
                            val next = !showFormatBar
                            showFormatBar = next
                            if (!next) showMarkdownPreview = false
                            composerFocusRequester.requestFocus()
                        },
                        onToggleEmojiKeyboard = {
                            if (isEmojiKeyboardOpen) {
                                onEmojiKeyboardOpenChange(false)
                                composerFocusRequester.requestFocus()
                                keyboardController?.show()
                            } else {
                                keyboardController?.hide()
                                onEmojiKeyboardOpenChange(true)
                            }
                        },
                        onTextFieldTapped = {
                            if (isEmojiKeyboardOpen) {
                                onEmojiKeyboardOpenChange(false)
                                keyboardController?.show()
                            }
                        },
                        focusRequester = composerFocusRequester,
                        onAttachClick =
                            if (canSendRichMessage) {
                                {
                                    onEmojiKeyboardOpenChange(false)
                                    onOpenAttachmentPicker()
                                }
                            } else {
                                null
                            },
                        onCameraClick =
                            if (canSendRichMessage) {
                                {
                                    onEmojiKeyboardOpenChange(false)
                                    onOpenQuickCamera()
                                }
                            } else {
                                null
                            },
                        onSendClick = {
                            val textToSend = draftTextState.text.toString().trim()
                            if (textToSend.isBlank()) return@WhatsAppReplyComposerBar
                            val editingMsg = editingTargetMessage
                            if (editingMsg != null) {
                                draftTextState.clearText()
                                showFormatBar = false
                                showMarkdownPreview = false
                                onDismissEdit()
                                onConfirmEdit(editingMsg, textToSend)
                            } else {
                                val replyMsg = replyTargetMessage
                                draftTextState.clearText()
                                showFormatBar = false
                                showMarkdownPreview = false
                                onDismissReply()
                                onSendTextMessage(textToSend, replyMsg)
                            }
                        },
                        enterToSend = enterToSend,
                        canRecordVoice = canSendRichMessage && editingTargetMessage == null,
                        isHoldRecording = voiceRecordMode == VoiceRecordUiMode.HOLD_RECORDING,
                        onStartVoiceRecording = onStartVoiceRecording,
                        onHoldDragProgress = { cancelFrac, lockFrac ->
                            holdCancelFraction.floatValue = cancelFrac
                            holdLockFraction.floatValue = lockFrac
                        },
                        onCancelVoiceRecording = {
                            holdCancelFraction.floatValue = 0f
                            holdLockFraction.floatValue = 0f
                            onCancelVoiceRecording()
                        },
                        onLockVoiceRecording = {
                            holdCancelFraction.floatValue = 0f
                            holdLockFraction.floatValue = 0f
                            onLockVoiceRecording()
                        },
                        onReleaseVoiceRecording = {
                            holdCancelFraction.floatValue = 0f
                            holdLockFraction.floatValue = 0f
                            onReleaseVoiceRecording()
                        },
                        onClickLockVoiceRecording = onClickLockVoiceRecording,
                    )
                    if (voiceRecordMode == VoiceRecordUiMode.HOLD_RECORDING) {
                        ChatVoiceRecordingHoldBarHost(
                            palette = palette,
                            snapshotFlow = audioRecorder.snapshot,
                            cancelFractionState = holdCancelFraction,
                            lockFractionState = holdLockFraction,
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = isEmojiKeyboardOpen && voiceRecordMode == VoiceRecordUiMode.IDLE,
            enter = fadeIn(tween(120)) + slideInVertically(tween(140)) { it / 6 },
            exit = fadeOut(tween(100)) + slideOutVertically(tween(100)) { it / 6 },
        ) {
            WhatsAppEmojiKeyboardPanel(
                palette = palette,
                isDark = isDark,
                canDelete = draftTextState.text.isNotEmpty(),
                reuseHolder = emojiPickerReuseHolder,
                onEmojiSelected = { emoji ->
                    insertTextIntoState(draftTextState, emoji)
                },
                onBackspaceClick = {
                    deleteGraphemeFromState(draftTextState)
                },
                onSwitchToKeyboard = {
                    onEmojiKeyboardOpenChange(false)
                    composerFocusRequester.requestFocus()
                    keyboardController?.show()
                },
            )
        }
    }
}

private fun shouldSendOnEnterKeyEvent(
    keyEvent: KeyEvent,
    enterToSend: Boolean,
    hasDraft: Boolean,
): Boolean {
    if (!enterToSend || !hasDraft) return false
    if (keyEvent.type != KeyEventType.KeyDown || keyEvent.isShiftPressed) return false
    return keyEvent.key == Key.Enter || keyEvent.key == Key.NumPadEnter
}

@OptIn(ExperimentalFoundationApi::class)
@Suppress("LongParameterList", "CyclomaticComplexMethod")
@Composable
private fun WhatsAppReplyComposerBar(
    palette: ChatWindowPalette,
    draftState: TextFieldState,
    receiveContentListener: ReceiveContentListener?,
    isEmojiKeyboardOpen: Boolean,
    isEditing: Boolean = false,
    isFormatBarOpen: Boolean = false,
    isPreviewOpen: Boolean = false,
    onTogglePreview: () -> Unit = {},
    onApplyMarkdownFormat: (ChatMarkdownFormat) -> Unit = {},
    onToggleFormatBar: () -> Unit = {},
    onToggleEmojiKeyboard: () -> Unit,
    onTextFieldTapped: () -> Unit,
    focusRequester: FocusRequester,
    onAttachClick: (() -> Unit)? = null,
    onCameraClick: (() -> Unit)? = null,
    onSendClick: () -> Unit,
    enterToSend: Boolean = false,
    canRecordVoice: Boolean = false,
    isHoldRecording: Boolean = false,
    onStartVoiceRecording: () -> Boolean = { false },
    onHoldDragProgress: (cancelFraction: Float, lockFraction: Float) -> Unit = { _, _ -> },
    onCancelVoiceRecording: () -> Unit = {},
    onLockVoiceRecording: () -> Unit = {},
    onReleaseVoiceRecording: () -> Unit = {},
    onClickLockVoiceRecording: () -> Unit = {},
) {
    val hasDraft by remember(draftState) { derivedStateOf { draftState.text.isNotBlank() } }
    val hasSelection by remember(draftState) { derivedStateOf { !draftState.selection.collapsed } }
    val hasMarkdownSyntax by remember(draftState, isFormatBarOpen) {
        derivedStateOf {
            isFormatBarOpen && ChatMarkdownParser.mightContainMarkdown(draftState.text)
        }
    }
    val showMicMode = !hasDraft && canRecordVoice
    val showIntegratedPreview = isFormatBarOpen && isPreviewOpen && hasMarkdownSyntax

    val textFieldInteractionSource = remember { MutableInteractionSource() }
    val latestOnTextFieldTapped by rememberUpdatedState(onTextFieldTapped)
    LaunchedEffect(textFieldInteractionSource) {
        textFieldInteractionSource.interactions.collect { interaction ->
            if (interaction is PressInteraction.Release) {
                latestOnTextFieldTapped()
            }
        }
    }
    val sendScale by
        animateFloatAsState(
            targetValue = if (hasDraft || showMicMode) 1f else 0.94f,
            animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
            label = "SendButtonScale",
        )
    val sendContainerColor by
        animateColorAsState(
            targetValue =
                if (hasDraft || showMicMode) {
                    palette.accent
                } else {
                    palette.accent.copy(alpha = 0.38f)
                },
            animationSpec = tween(180),
            label = "SendButtonColor",
        )
    val fieldBorderColor by
        animateColorAsState(
            targetValue =
                if (hasDraft || isFormatBarOpen) palette.accent.copy(alpha = 0.38f) else palette.incomingBorder,
            animationSpec = tween(200),
            label = "ComposerFieldBorder",
        )
    val fieldCornerRadius by
        animateDpAsState(
            targetValue = if (isFormatBarOpen) 20.dp else 28.dp,
            animationSpec = tween(180),
            label = "ComposerFieldCorner",
        )

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(fieldCornerRadius),
            color = palette.composerFieldBg,
            border = BorderStroke(0.5.dp, fieldBorderColor),
            tonalElevation = 2.dp,
            shadowElevation = 1.dp,
            modifier =
                Modifier
                    .weight(1f)
                    .graphicsLayer { alpha = if (isHoldRecording) 0f else 1f },
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                AnimatedVisibility(
                    visible = isFormatBarOpen,
                    enter = fadeIn(tween(120)) + expandVertically(expandFrom = Alignment.Top, animationSpec = tween(160)),
                    exit = fadeOut(tween(90)) + shrinkVertically(shrinkTowards = Alignment.Top, animationSpec = tween(130)),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        ChatComposerMarkdownBar(
                            draftState = draftState,
                            palette = palette,
                            canPreview = hasMarkdownSyntax,
                            isPreviewOpen = showIntegratedPreview,
                            onTogglePreview = onTogglePreview,
                            onFormat = onApplyMarkdownFormat,
                        )
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = palette.incomingBorder.copy(alpha = 0.55f),
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.Bottom,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    IconButton(
                        onClick = onToggleEmojiKeyboard,
                        modifier =
                            Modifier
                                .padding(start = 6.dp, bottom = 8.dp)
                                .size(40.dp),
                    ) {
                        Icon(
                            imageVector =
                                if (isEmojiKeyboardOpen) {
                                    Icons.Default.Keyboard
                                } else {
                                    Icons.Outlined.EmojiEmotions
                                },
                            contentDescription =
                                if (isEmojiKeyboardOpen) {
                                    "Switch to keyboard"
                                } else {
                                    "Open emoji picker"
                                },
                            tint = if (isEmojiKeyboardOpen) palette.accent else palette.incomingMeta,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    val markdownOutputTransformation =
                        remember(palette.incomingMeta, palette.accent) {
                            ChatMarkdownOutputTransformation(
                                markerColor = palette.incomingMeta.copy(alpha = 0.5f),
                                accentColor = palette.accent,
                                codeBackgroundColor = palette.accent.copy(alpha = 0.14f),
                            )
                        }
                    val markdownEnterTransformation =
                        remember {
                            ChatMarkdownEnterInputTransformation()
                        }
                    if (showIntegratedPreview) {
                        ChatMarkdownInlinePreviewContent(
                            rawText = draftState.text.toString(),
                            palette = palette,
                            onTapToEdit = onTogglePreview,
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 56.dp)
                                    .padding(horizontal = 12.dp, vertical = 14.dp),
                        )
                    } else {
                        OutlinedTextField(
                            state = draftState,
                            interactionSource = textFieldInteractionSource,
                            inputTransformation = markdownEnterTransformation,
                            outputTransformation = markdownOutputTransformation,
                            placeholder = {
                                Text(
                                    text = "Message",
                                    color = palette.incomingMeta,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 1, maxHeightInLines = 4),
                            keyboardOptions =
                                if (enterToSend) {
                                    KeyboardOptions(imeAction = ImeAction.Send)
                                } else {
                                    KeyboardOptions.Default
                                },
                            onKeyboardAction =
                                if (enterToSend) {
                                    KeyboardActionHandler {
                                        if (hasDraft) {
                                            onSendClick()
                                        }
                                    }
                                } else {
                                    null
                                },
                            colors =
                                OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent,
                                    focusedTextColor = palette.incomingText,
                                    unfocusedTextColor = palette.incomingText,
                                    focusedBorderColor = Color.Transparent,
                                    unfocusedBorderColor = Color.Transparent,
                                ),
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .focusRequester(focusRequester)
                                    .appendTextContextMenuComponents {
                                        if (!draftState.selection.collapsed) {
                                            separator()
                                            item(key = "md_bold", label = "Bold") {
                                                onApplyMarkdownFormat(ChatMarkdownFormat.BOLD)
                                                close()
                                            }
                                            item(key = "md_italic", label = "Italic") {
                                                onApplyMarkdownFormat(ChatMarkdownFormat.ITALIC)
                                                close()
                                            }
                                            item(key = "md_strike", label = "Strike") {
                                                onApplyMarkdownFormat(ChatMarkdownFormat.STRIKETHROUGH)
                                                close()
                                            }
                                            item(key = "md_code", label = "Code") {
                                                onApplyMarkdownFormat(ChatMarkdownFormat.INLINE_CODE)
                                                close()
                                            }
                                        }
                                    }
                                    .onPreviewKeyEvent { keyEvent ->
                                        val shortcutFormat = resolveMarkdownShortcut(keyEvent)
                                        when {
                                            shortcutFormat != null -> {
                                                onApplyMarkdownFormat(shortcutFormat)
                                                true
                                            }
                                            shouldSendOnEnterKeyEvent(keyEvent, enterToSend, hasDraft) -> {
                                                onSendClick()
                                                true
                                            }
                                            else -> false
                                        }
                                    }
                                    .then(
                                        if (receiveContentListener != null) {
                                            Modifier.contentReceiver(receiveContentListener)
                                        } else {
                                            Modifier
                                        },
                                    ),
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier =
                            Modifier
                                .defaultMinSize(minHeight = 56.dp)
                                .padding(end = 6.dp),
                    ) {
                        IconButton(
                            onClick = onToggleFormatBar,
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.TextFormat,
                                contentDescription = if (isFormatBarOpen) "Hide formatting" else "Formatting options",
                                tint = if (isFormatBarOpen || hasSelection) palette.accent else palette.incomingMeta,
                                modifier = Modifier.size(21.dp),
                            )
                        }
                        if (onAttachClick != null && !isEditing) {
                            IconButton(
                                onClick = onAttachClick,
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AttachFile,
                                    contentDescription = "Attach media or share",
                                    tint = palette.incomingMeta,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        AnimatedVisibility(
                            visible = !hasDraft && !isFormatBarOpen && onCameraClick != null,
                            enter = fadeIn(tween(150)) + expandHorizontally(tween(150)) + scaleIn(initialScale = 0.85f),
                            exit = fadeOut(tween(100)) + shrinkHorizontally(tween(120)) + scaleOut(targetScale = 0.85f),
                        ) {
                            IconButton(
                                onClick = { onCameraClick?.invoke() },
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CameraAlt,
                                    contentDescription = "Quick camera",
                                    tint = palette.incomingMeta,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
        AnimatedContent(
            targetState = showMicMode,
            transitionSpec = {
                (fadeIn(tween(140)) + scaleIn(initialScale = 0.85f, animationSpec = tween(140)))
                    .togetherWith(fadeOut(tween(100)) + scaleOut(targetScale = 0.85f, animationSpec = tween(100)))
            },
            label = "ComposerMicOrSendTransition",
        ) { isMic ->
            if (isMic) {
                ChatComposerMicButton(
                    containerColor = sendContainerColor,
                    onAccentColor = palette.onAccent,
                    scale = sendScale,
                    isHoldRecording = isHoldRecording,
                    onStartVoiceRecording = onStartVoiceRecording,
                    onHoldDragProgress = onHoldDragProgress,
                    onCancelVoiceRecording = onCancelVoiceRecording,
                    onLockVoiceRecording = onLockVoiceRecording,
                    onReleaseVoiceRecording = onReleaseVoiceRecording,
                    onClickLockVoiceRecording = onClickLockVoiceRecording,
                )
            } else {
                FilledIconButton(
                    onClick = onSendClick,
                    enabled = hasDraft,
                    colors =
                        IconButtonDefaults.filledIconButtonColors(
                            containerColor = sendContainerColor,
                            contentColor = palette.onAccent,
                            disabledContainerColor = sendContainerColor,
                            disabledContentColor = palette.onAccent.copy(alpha = 0.78f),
                        ),
                    modifier =
                        Modifier
                            .padding(bottom = 4.dp)
                            .size(48.dp)
                            .graphicsLayer {
                                scaleX = sendScale
                                scaleY = sendScale
                            }.testTag("chat_send_button"),
                ) {
                    Icon(
                        imageVector = if (isEditing) Icons.Default.Check else Icons.AutoMirrored.Filled.Send,
                        contentDescription = if (isEditing) "Save edit" else "Send message",
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatComposerEditingBanner(
    editingMessage: ChatMessageEntity,
    palette: ChatWindowPalette,
    onDismiss: () -> Unit,
) {
    Surface(
        color = palette.composerFieldBg,
        border = BorderStroke(0.5.dp, palette.accent.copy(alpha = 0.35f)),
        shape = RoundedCornerShape(14.dp),
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Edit,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(18.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Editing message",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.accent,
                    maxLines = 1,
                )
                Text(
                    text = ChatMarkdownParser.stripToPlainPreview(editingMessage.body),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.incomingMeta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Cancel edit",
                    tint = palette.incomingMeta,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun ChatComposerMarkdownBar(
    draftState: TextFieldState,
    palette: ChatWindowPalette,
    canPreview: Boolean,
    isPreviewOpen: Boolean,
    onTogglePreview: () -> Unit,
    onFormat: (ChatMarkdownFormat) -> Unit,
) {
    val activeFormats by remember(draftState) {
        derivedStateOf {
            ChatMarkdownFormatter.activeFormats(
                text = draftState.text.toString(),
                selectionStart = draftState.selection.start,
                selectionEnd = draftState.selection.end,
            )
        }
    }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(38.dp)
                .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier =
                Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChatMarkdownIconButton(ChatMarkdownFormat.BOLD, ChatMarkdownFormat.BOLD in activeFormats, palette, onFormat)
            ChatMarkdownIconButton(ChatMarkdownFormat.ITALIC, ChatMarkdownFormat.ITALIC in activeFormats, palette, onFormat)
            ChatMarkdownIconButton(
                ChatMarkdownFormat.STRIKETHROUGH,
                ChatMarkdownFormat.STRIKETHROUGH in activeFormats,
                palette,
                onFormat,
            )
            ComposerToolbarDivider(palette.incomingBorder)
            ChatMarkdownIconButton(ChatMarkdownFormat.INLINE_CODE, ChatMarkdownFormat.INLINE_CODE in activeFormats, palette, onFormat)
            ChatMarkdownIconButton(ChatMarkdownFormat.CODE_BLOCK, ChatMarkdownFormat.CODE_BLOCK in activeFormats, palette, onFormat)
            ComposerToolbarDivider(palette.incomingBorder)
            ChatMarkdownIconButton(ChatMarkdownFormat.QUOTE, ChatMarkdownFormat.QUOTE in activeFormats, palette, onFormat)
            ChatMarkdownIconButton(ChatMarkdownFormat.BULLET_LIST, ChatMarkdownFormat.BULLET_LIST in activeFormats, palette, onFormat)
            ChatMarkdownIconButton(
                ChatMarkdownFormat.NUMBERED_LIST,
                ChatMarkdownFormat.NUMBERED_LIST in activeFormats,
                palette,
                onFormat,
            )
            ChatMarkdownIconButton(
                ChatMarkdownFormat.CHECKLIST,
                ChatMarkdownFormat.CHECKLIST in activeFormats,
                palette,
                onFormat,
            )
        }
        if (canPreview) {
            ComposerToolbarDivider(palette.incomingBorder)
            IconButton(
                onClick = onTogglePreview,
                modifier =
                    Modifier
                        .size(30.dp)
                        .semantics {
                            contentDescription = if (isPreviewOpen) "Edit markdown" else "Preview formatted message"
                        },
            ) {
                Icon(
                    imageVector = if (isPreviewOpen) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = null,
                    tint = if (isPreviewOpen) palette.accent else palette.incomingMeta,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun ComposerToolbarDivider(color: Color) {
    Box(
        modifier =
            Modifier
                .padding(horizontal = 4.dp)
                .width(1.dp)
                .height(16.dp)
                .background(color.copy(alpha = 0.45f)),
    )
}

@Composable
private fun ChatMarkdownIconButton(
    format: ChatMarkdownFormat,
    isActive: Boolean,
    palette: ChatWindowPalette,
    onFormat: (ChatMarkdownFormat) -> Unit,
) {
    val icon =
        when (format) {
            ChatMarkdownFormat.BOLD -> Icons.Default.FormatBold
            ChatMarkdownFormat.ITALIC -> Icons.Default.FormatItalic
            ChatMarkdownFormat.STRIKETHROUGH -> Icons.Default.FormatStrikethrough
            ChatMarkdownFormat.INLINE_CODE -> Icons.Default.Code
            ChatMarkdownFormat.CODE_BLOCK -> Icons.Default.DataObject
            ChatMarkdownFormat.QUOTE -> Icons.Default.FormatQuote
            ChatMarkdownFormat.BULLET_LIST -> Icons.Default.FormatListBulleted
            ChatMarkdownFormat.NUMBERED_LIST -> Icons.Default.FormatListNumbered
            ChatMarkdownFormat.CHECKLIST -> Icons.Default.CheckBox
        }
    val description =
        if (format.shortcutHint.isNotBlank()) "${format.tooltip} (${format.shortcutHint})" else format.tooltip
    Surface(
        onClick = { onFormat(format) },
        shape = RoundedCornerShape(8.dp),
        color = if (isActive) palette.accent.copy(alpha = 0.16f) else Color.Transparent,
        modifier = Modifier.size(30.dp).semantics { contentDescription = description },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isActive) palette.accent else palette.incomingText.copy(alpha = 0.85f),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun ChatMarkdownInlinePreviewContent(
    rawText: String,
    palette: ChatWindowPalette,
    onTapToEdit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val previewAnnotated =
        remember(rawText, palette.accent) {
            buildChatMessageAnnotatedText(
                body = rawText,
                entities = emptyList(),
                highlightQuery = "",
                linkColor = palette.accent,
                enableLinkClicks = false,
                onEntityClick = {},
            )
        }
    Surface(
        onClick = onTapToEdit,
        color = Color.Transparent,
        modifier = modifier,
    ) {
        Text(
            text = previewAnnotated,
            style = MaterialTheme.typography.bodyLarge,
            color = palette.incomingText,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private class ChatMarkdownOutputTransformation(
    markerColor: Color,
    accentColor: Color,
    codeBackgroundColor: Color,
) : OutputTransformation {
    private val markerStyle = SpanStyle(color = markerColor)
    private val boldStyle = SpanStyle(fontWeight = FontWeight.Bold)
    private val italicStyle = SpanStyle(fontStyle = FontStyle.Italic)
    private val strikeStyle = SpanStyle(textDecoration = TextDecoration.LineThrough)
    private val codeStyle = SpanStyle(fontFamily = FontFamily.Monospace, background = codeBackgroundColor)
    private val listMarkerStyle = SpanStyle(color = accentColor, fontWeight = FontWeight.Bold)

    private var cachedText: String = ""
    private var cachedSpans: List<ChatMarkdownEditorSpan> = emptyList()

    override fun TextFieldBuffer.transformOutput() {
        val seq = asCharSequence()
        if (seq.isEmpty() || !ChatMarkdownParser.mightContainMarkdown(seq)) return
        val raw = seq.toString()
        val spans =
            if (raw == cachedText) {
                cachedSpans
            } else {
                ChatMarkdownParser.parseForRawEditor(raw).also {
                    cachedText = raw
                    cachedSpans = it
                }
            }
        if (spans.isEmpty()) return
        for (i in spans.indices) {
            val span = spans[i]
            val start = span.start.coerceIn(0, length)
            val end = span.end.coerceIn(start, length)
            if (end <= start) continue
            val style =
                when (span.role) {
                    ChatMarkdownEditorRole.MARKER -> markerStyle
                    ChatMarkdownEditorRole.BOLD -> boldStyle
                    ChatMarkdownEditorRole.ITALIC,
                    ChatMarkdownEditorRole.QUOTE,
                    -> italicStyle
                    ChatMarkdownEditorRole.STRIKETHROUGH -> strikeStyle
                    ChatMarkdownEditorRole.INLINE_CODE,
                    ChatMarkdownEditorRole.CODE_BLOCK,
                    -> codeStyle
                    ChatMarkdownEditorRole.LIST_MARKER -> listMarkerStyle
                }
            addStyle(style, start, end)
        }
    }
}

private class ChatMarkdownEnterInputTransformation : InputTransformation {
    override fun TextFieldBuffer.transformInput() {
        val range = if (changes.changeCount == 1) changes.getRange(0) else null
        val seq = asCharSequence()
        val isSingleChar = range != null && range.length == 1
        val isNewlineInsert = isSingleChar && range.start in seq.indices && seq[range.start] == '\n'
        if (isNewlineInsert) {
            applyEnterTransform(seq, range.start, range.end)
        }
    }

    private fun TextFieldBuffer.applyEnterTransform(
        seq: CharSequence,
        newlinePos: Int,
        rangeEnd: Int,
    ) {
        // Scan only the line immediately preceding the inserted newline (no full-buffer copy).
        val lineStart = findLineStart(seq, newlinePos)
        if (lineStart >= newlinePos) return

        val checklistMatch = ChatMarkdownParser.matchChecklistPrefix(seq, lineStart, newlinePos)
        val numPrefixLen =
            if (checklistMatch == null) {
                ChatMarkdownParser.matchNumberedListPrefix(seq, lineStart, newlinePos)
            } else {
                0
            }
        val prefixLen = resolvePrefixLen(seq, lineStart, newlinePos, checklistMatch != null, numPrefixLen)
        if (prefixLen == 0) return

        if (!hasNonWhitespace(seq, lineStart + prefixLen, newlinePos)) {
            if (isRestOfLineBlank(seq, rangeEnd)) {
                // Surgical delete of empty prefix + inserted newline (exit list).
                replace(lineStart, rangeEnd, "")
                selection = TextRange(lineStart)
            }
        } else {
            val nextPrefix = buildNextPrefix(seq, lineStart, prefixLen, checklistMatch != null, numPrefixLen)
            // Surgical insert right after the newline — never replaces the entire IME buffer.
            replace(rangeEnd, rangeEnd, nextPrefix)
            selection = TextRange(rangeEnd + nextPrefix.length)
        }
    }

    private fun findLineStart(
        seq: CharSequence,
        newlinePos: Int,
    ): Int {
        var lineStart = newlinePos
        while (lineStart > 0 && seq[lineStart - 1] != '\n') {
            lineStart--
        }
        return lineStart
    }

    private fun resolvePrefixLen(
        seq: CharSequence,
        lineStart: Int,
        newlinePos: Int,
        isChecklist: Boolean,
        numPrefixLen: Int,
    ): Int {
        val hasSpacePrefixedMarker =
            newlinePos - lineStart >= 2 &&
                seq[lineStart + 1] == ' ' &&
                (seq[lineStart] == '>' || seq[lineStart] == '-' || seq[lineStart] == '*')
        return when {
            isChecklist -> ChatMarkdownParser.matchChecklistPrefix(seq, lineStart, newlinePos)?.prefixLen ?: 0
            hasSpacePrefixedMarker -> 2
            numPrefixLen > 0 -> numPrefixLen
            else -> 0
        }
    }

    private fun hasNonWhitespace(
        seq: CharSequence,
        start: Int,
        end: Int,
    ): Boolean = (start until end).any { !seq[it].isWhitespace() }

    private fun isRestOfLineBlank(
        seq: CharSequence,
        from: Int,
    ): Boolean {
        var idx = from
        var blank = true
        while (idx < seq.length && seq[idx] != '\n') {
            if (!seq[idx].isWhitespace()) {
                blank = false
                break
            }
            idx++
        }
        return blank
    }

    private fun buildNextPrefix(
        seq: CharSequence,
        lineStart: Int,
        prefixLen: Int,
        isChecklist: Boolean,
        numPrefixLen: Int,
    ): String =
        when {
            isChecklist -> "- [ ] "
            numPrefixLen > 0 -> {
                var num = 0
                for (i in lineStart until (lineStart + numPrefixLen)) {
                    val c = seq[i]
                    if (c in '0'..'9') num = num * 10 + (c - '0') else break
                }
                "${(if (num > 0) num else 1) + 1}. "
            }
            else -> seq.subSequence(lineStart, lineStart + prefixLen).toString()
        }
}

private fun resolveMarkdownShortcut(event: KeyEvent): ChatMarkdownFormat? {
    if (event.type != KeyEventType.KeyDown) return null
    val cmd = event.isCtrlPressed || event.isMetaPressed
    if (!cmd) return null
    return when {
        event.isShiftPressed && event.key == Key.X -> ChatMarkdownFormat.STRIKETHROUGH
        event.isShiftPressed && event.key == Key.C -> ChatMarkdownFormat.CODE_BLOCK
        event.isShiftPressed && event.key == Key.Period -> ChatMarkdownFormat.QUOTE
        event.isShiftPressed && event.key == Key.Eight -> ChatMarkdownFormat.BULLET_LIST
        event.isShiftPressed && event.key == Key.Seven -> ChatMarkdownFormat.NUMBERED_LIST
        event.isShiftPressed && event.key == Key.Nine -> ChatMarkdownFormat.CHECKLIST
        !event.isShiftPressed && event.key == Key.B -> ChatMarkdownFormat.BOLD
        !event.isShiftPressed && event.key == Key.I -> ChatMarkdownFormat.ITALIC
        !event.isShiftPressed && event.key == Key.E -> ChatMarkdownFormat.INLINE_CODE
        else -> null
    }
}

@Suppress("LongParameterList")
@Composable
private fun ChatComposerMicButton(
    containerColor: Color,
    onAccentColor: Color,
    scale: Float,
    isHoldRecording: Boolean,
    onStartVoiceRecording: () -> Boolean,
    onHoldDragProgress: (cancelFraction: Float, lockFraction: Float) -> Unit,
    onCancelVoiceRecording: () -> Unit,
    onLockVoiceRecording: () -> Unit,
    onReleaseVoiceRecording: () -> Unit,
    onClickLockVoiceRecording: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val cancelThresholdPx = with(density) { 96.dp.toPx() }
    val lockThresholdPx = with(density) { 72.dp.toPx() }

    val latestStartRec by rememberUpdatedState(onStartVoiceRecording)
    val latestDragProgress by rememberUpdatedState(onHoldDragProgress)
    val latestCancelRec by rememberUpdatedState(onCancelVoiceRecording)
    val latestLockRec by rememberUpdatedState(onLockVoiceRecording)
    val latestReleaseRec by rememberUpdatedState(onReleaseVoiceRecording)

    Surface(
        shape = CircleShape,
        color = containerColor,
        contentColor = onAccentColor,
        modifier =
            Modifier
                .padding(bottom = 4.dp)
                .size(48.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    alpha = if (isHoldRecording) 0f else 1f
                }.semantics {
                    contentDescription = "Record voice message"
                    onClick(label = "Lock voice recording") {
                        onClickLockVoiceRecording()
                        true
                    }
                }.pointerInput(cancelThresholdPx, lockThresholdPx) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        if (!latestStartRec()) return@awaitEachGesture
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        var totalDx = 0f
                        var totalDy = 0f
                        var outcomeLocked = false
                        var outcomeCanceled = false
                        var tracking = true
                        while (tracking) {
                            val event = awaitPointerEvent()
                            val change =
                                event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull()
                            if (change == null || !change.pressed) {
                                change?.consume()
                                tracking = false
                            } else {
                                val delta = change.position - change.previousPosition
                                totalDx += delta.x
                                totalDy += delta.y
                                change.consume()
                                val cancelFrac = (-totalDx / cancelThresholdPx).coerceIn(0f, 1f)
                                val lockFrac = (-totalDy / lockThresholdPx).coerceIn(0f, 1f)
                                latestDragProgress(cancelFrac, lockFrac)
                                if (cancelFrac >= 1f) {
                                    outcomeCanceled = true
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    latestCancelRec()
                                    tracking = false
                                } else if (lockFrac >= 1f) {
                                    outcomeLocked = true
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    latestLockRec()
                                    tracking = false
                                }
                            }
                        }
                        if (!outcomeLocked && !outcomeCanceled) {
                            latestReleaseRec()
                        }
                    }
                }.testTag("chat_mic_button"),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Default.Mic,
                contentDescription = null,
            )
        }
    }
}

@Composable
private fun WhatsAppEmojiKeyboardPanel(
    palette: ChatWindowPalette,
    isDark: Boolean,
    canDelete: Boolean,
    reuseHolder: ChatEmojiPickerReuseHolder,
    onEmojiSelected: (String) -> Unit,
    onBackspaceClick: () -> Unit,
    onSwitchToKeyboard: () -> Unit,
) {
    Surface(
        color = palette.composerFieldBg,
        tonalElevation = 2.dp,
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag("chat_emoji_keyboard_panel"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(thickness = 0.5.dp, color = palette.incomingBorder)
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Emoji",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.incomingMeta,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    IconButton(
                        onClick = onSwitchToKeyboard,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Keyboard,
                            contentDescription = "Open keyboard",
                            tint = palette.incomingMeta,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(
                        onClick = onBackspaceClick,
                        enabled = canDelete,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Backspace,
                            contentDescription = "Delete emoji or character",
                            tint = if (canDelete) palette.incomingText else palette.incomingMeta.copy(alpha = 0.4f),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
            ChatEmojiPickerView(
                isDark = isDark,
                onEmojiPicked = onEmojiSelected,
                reuseHolder = reuseHolder,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(260.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun rememberRichContentReceiveListener(
    canSendRichMessage: Boolean,
    onReceiveRichUris: (uris: List<Uri>, fromKeyboard: Boolean, retainToken: Any?) -> Unit,
): ReceiveContentListener? =
    remember(canSendRichMessage) {
        if (!canSendRichMessage) {
            null
        } else {
            ReceiveContentListener { transferableContent ->
                val clipData = transferableContent.clipEntry.clipData
                val hasUriItem =
                    (0 until clipData.itemCount).any { idx ->
                        clipData.getItemAt(idx).uri != null
                    }
                if (!hasUriItem) {
                    return@ReceiveContentListener transferableContent
                }
                val receivedUris = mutableListOf<Uri>()
                val remaining =
                    transferableContent.consume { item ->
                        val uri = item.uri
                        if (uri != null) {
                            receivedUris.add(uri)
                            true
                        } else {
                            false
                        }
                    }
                if (receivedUris.isNotEmpty()) {
                    val fromKeyboard =
                        transferableContent.source == TransferableContent.Source.Keyboard
                    onReceiveRichUris(receivedUris, fromKeyboard, transferableContent)
                }
                remaining
            }
        }
    }

@Composable
private fun TypingSignalEffect(
    chatId: String,
    enabled: Boolean,
    draftTextState: TextFieldState,
    onSendTypingSignal: (Boolean) -> Unit,
) {
    if (!enabled) return
    val currentCallback by rememberUpdatedState(onSendTypingSignal)
    LaunchedEffect(chatId) {
        var lastSentActive = false
        var lastActiveSignalAtMs = 0L
        snapshotFlow { draftTextState.text.isNotEmpty() to draftTextState.text.length }
            .collect { (isTypingNow, _) ->
                val now = System.currentTimeMillis()
                if (isTypingNow) {
                    if (!lastSentActive || now - lastActiveSignalAtMs >= 2500L) {
                        currentCallback(true)
                        lastSentActive = true
                        lastActiveSignalAtMs = now
                    }
                } else if (lastSentActive) {
                    currentCallback(false)
                    lastSentActive = false
                    lastActiveSignalAtMs = 0L
                }
            }
    }
}

@Composable
private fun ChatDetailComposerBanners(
    editingTargetMessage: ChatMessageEntity?,
    replyTargetMessage: ChatMessageEntity?,
    lastReplyTarget: ChatMessageEntity?,
    palette: ChatWindowPalette,
    onDismissEdit: () -> Unit,
    onDismissReply: () -> Unit,
) {
    AnimatedVisibility(
        visible = editingTargetMessage != null,
        enter =
            expandVertically(
                expandFrom = Alignment.Bottom,
                animationSpec = spring(stiffness = Spring.StiffnessMedium),
            ) + fadeIn(tween(150)),
        exit =
            shrinkVertically(
                shrinkTowards = Alignment.Bottom,
                animationSpec = tween(120),
            ) + fadeOut(tween(100)),
    ) {
        editingTargetMessage?.let { editMsg ->
            ChatComposerEditingBanner(
                editingMessage = editMsg,
                palette = palette,
                onDismiss = onDismissEdit,
            )
        }
    }
    AnimatedVisibility(
        visible = replyTargetMessage != null && editingTargetMessage == null,
        enter =
            expandVertically(
                expandFrom = Alignment.Bottom,
                animationSpec = spring(stiffness = Spring.StiffnessMedium),
            ) + fadeIn(tween(150)),
        exit =
            shrinkVertically(
                shrinkTowards = Alignment.Bottom,
                animationSpec = tween(120),
            ) + fadeOut(tween(100)),
    ) {
        lastReplyTarget?.let { replyMsg ->
            ChatComposerReplyBanner(
                replyTo = replyMsg,
                palette = palette,
                onDismiss = onDismissReply,
            )
        }
    }
}

@Composable
private fun MentionSuggestionBar(
    candidates: List<ChatMentionCandidate>,
    palette: ChatWindowPalette,
    onSelect: (ChatMentionCandidate) -> Unit,
) {
    val context = LocalContext.current
    Surface(
        color = palette.composerFieldBg,
        border = BorderStroke(0.5.dp, palette.incomingBorder),
        tonalElevation = 2.dp,
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag("mention_suggestion_bar"),
    ) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(
                items = candidates,
                key = { "${it.peerId}:${it.username}" },
            ) { candidate ->
                val avatarBitmap =
                    remember(candidate.avatarUri, candidate.peerId, candidate.displayName) {
                        val path =
                            PeerProfileImageStore.resolvePeerImagePath(
                                context = context,
                                pathOrUri = candidate.avatarUri,
                                peerId = candidate.peerId,
                                name = candidate.displayName,
                            )
                        if (path.isNotBlank()) {
                            PeerProfileImageStore.loadBitmap(context, path, maxDimPx = 96)?.asImageBitmap()
                        } else {
                            null
                        }
                    }
                Surface(
                    onClick = { onSelect(candidate) },
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    border = BorderStroke(0.5.dp, palette.accent.copy(alpha = 0.25f)),
                    modifier = Modifier.testTag("mention_chip_${candidate.username}"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(22.dp),
                        ) {
                            if (avatarBitmap != null) {
                                Image(
                                    bitmap = avatarBitmap,
                                    contentDescription = candidate.displayName,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = candidate.displayName.take(1).uppercase(Locale.ROOT).ifBlank { "@" },
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                            }
                        }
                        Text(
                            text = candidate.displayName,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.incomingText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "@${candidate.username}",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.accent,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
