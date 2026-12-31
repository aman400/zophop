@file:Suppress("MatchingDeclarationName")

package dev.zophop.ui.chats.composer

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.content.ReceiveContentListener
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.contextmenu.builder.item
import androidx.compose.foundation.text.contextmenu.modifier.appendTextContextMenuComponents
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.core.ui.chat.composer.ChatComposerState
import dev.zophop.core.ui.chat.composer.ChatComposerStyle
import dev.zophop.core.ui.chat.composer.ComposerDraftPort
import dev.zophop.core.ui.chat.composer.ComposerTextPlugin
import dev.zophop.data.ChatMarkdownFormat
import dev.zophop.ui.chats.ChatWindowPalette
import dev.zophop.ui.chats.deleteGraphemeFromState
import dev.zophop.ui.chats.insertTextIntoState

/**
 * Adapts Compose Foundation [TextFieldState] to the shared KMP [ComposerDraftPort].
 */
@Stable
internal class TextFieldStateDraftPort(
    val textFieldState: TextFieldState,
) : ComposerDraftPort {
    override val text: CharSequence
        get() = textFieldState.text

    override val selectionStart: Int
        get() = textFieldState.selection.start

    override val selectionEnd: Int
        get() = textFieldState.selection.end

    override fun replaceAll(
        newText: String,
        selectionStart: Int,
        selectionEnd: Int,
    ) {
        textFieldState.edit {
            replace(0, length, newText)
            val s = selectionStart.coerceIn(0, length)
            val e = selectionEnd.coerceIn(0, length)
            selection = TextRange(s, e)
        }
    }

    override fun insertAtCursor(insertion: String) {
        insertTextIntoState(textFieldState, insertion)
    }

    override fun deletePreviousGrapheme() {
        deleteGraphemeFromState(textFieldState)
    }

    override fun clear() {
        textFieldState.clearText()
    }
}

internal fun ChatWindowPalette.toComposerStyle(isDark: Boolean): ChatComposerStyle {
    val headerTint = if (isDark) incomingText.copy(alpha = 0.045f) else accent.copy(alpha = 0.055f)
    val previewTint = if (isDark) incomingText.copy(alpha = 0.03f) else incomingMeta.copy(alpha = 0.06f)
    return ChatComposerStyle(
        fieldBg = composerFieldBg,
        headerBg = headerTint,
        previewBg = previewTint,
        borderColor = incomingBorder,
        focusedBorderColor = accent.copy(alpha = 0.42f),
        dividerColor = incomingBorder.copy(alpha = 0.50f),
        textColor = incomingText,
        metaColor = incomingMeta,
        accentColor = accent,
        onAccentColor = onAccent,
        isDark = isDark,
        collapsedCornerRadius = 28.dp,
        expandedCornerRadius = 20.dp,
        minInputRowHeight = 56.dp,
        primaryActionSize = 48.dp,
        horizontalPadding = 8.dp,
        verticalPadding = 6.dp,
        defaultPanelHeight = 280.dp,
        minPanelHeight = 240.dp,
        maxPanelHeight = 360.dp,
    )
}

/**
 * Tracks soft-keyboard height in pixels without recomposing the parent screen.
 */
@Composable
internal fun ComposerImeTrackerEffect(state: ChatComposerState) {
    val density = LocalDensity.current
    val imeInsets = WindowInsets.ime
    val minCacheThresholdPx = with(density) { 120.dp.roundToPx() }
    LaunchedEffect(state, imeInsets, density) {
        snapshotFlow { imeInsets.getBottom(density) }
            .collect { bottomPx ->
                state.updateImeBottomPx(bottomPx, minCacheThresholdPx)
            }
    }
}

@Composable
internal fun ComposerTypingSignalEffect(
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

internal fun shouldSendOnEnterKeyEvent(
    keyEvent: KeyEvent,
    enterToSend: Boolean,
    hasDraft: Boolean,
): Boolean {
    if (!enterToSend || !hasDraft) return false
    if (keyEvent.type != KeyEventType.KeyDown || keyEvent.isShiftPressed) return false
    return keyEvent.key == Key.Enter || keyEvent.key == Key.NumPadEnter
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AndroidComposerTextEditor(
    textFieldState: TextFieldState,
    state: ChatComposerState,
    style: ChatComposerStyle,
    focusRequester: FocusRequester,
    enterToSend: Boolean,
    inputTransformation: InputTransformation?,
    outputTransformation: OutputTransformation?,
    textPlugins: List<ComposerTextPlugin>,
    receiveContentListener: ReceiveContentListener?,
    onApplyMarkdownFormat: (ChatMarkdownFormat) -> Unit,
    onSendClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val latestState by rememberUpdatedState(state)
    LaunchedEffect(interactionSource) {
        interactionSource.interactions.collect { interaction ->
            if (interaction is PressInteraction.Release) {
                latestState.onEditorTapped()
            }
        }
    }

    OutlinedTextField(
        state = textFieldState,
        interactionSource = interactionSource,
        inputTransformation = inputTransformation,
        outputTransformation = outputTransformation,
        placeholder = {
            Text(
                text = "Message",
                color = style.metaColor,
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
                    if (textFieldState.text.isNotBlank()) {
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
                focusedTextColor = style.textColor,
                unfocusedTextColor = style.textColor,
                focusedBorderColor = Color.Transparent,
                unfocusedBorderColor = Color.Transparent,
            ),
        modifier =
            modifier
                .focusRequester(focusRequester)
                .appendTextContextMenuComponents {
                    if (!textFieldState.selection.collapsed) {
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
                }.onPreviewKeyEvent { keyEvent ->
                    val handledByPlugin = textPlugins.any { it.onPreviewKeyEvent(keyEvent, state) }
                    when {
                        handledByPlugin -> true
                        shouldSendOnEnterKeyEvent(keyEvent, enterToSend, textFieldState.text.isNotBlank()) -> {
                            onSendClick()
                            true
                        }
                        else -> false
                    }
                }.then(
                    if (receiveContentListener != null) {
                        Modifier.contentReceiver(receiveContentListener)
                    } else {
                        Modifier
                    },
                ),
    )
}
