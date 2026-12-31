package dev.zophop.core.ui.chat.composer

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * Unified, zero-jitter composer shell shared by Android and Desktop.
 *
 * Visually connects context headers (Edit / Reply / Attachment Processing),
 * collapsible live markdown preview strip, expandable formatting trays,
 * and the text editor inside ONE single bordered [Surface] separated by hairline dividers.
 */
@Composable
fun ChatComposerShell(
    state: ChatComposerState,
    registry: ChatComposerRegistry,
    style: ChatComposerStyle,
    capabilities: ChatComposerCapabilities,
    submissionHost: ChatComposerSubmissionHost,
    editorSlot: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
    useImeMatchedPanelContainer: Boolean = true,
) {
    CompositionLocalProvider(
        LocalChatComposerStyle provides style,
        LocalChatComposerCapabilities provides capabilities,
        LocalChatComposerSubmissionHost provides submissionHost,
    ) {
        val activeMode = registry.activeMode(state, capabilities)
        val activeBanner = registry.activeBanner(state, capabilities)
        val visibleTrays = registry.visibleTrays(state, capabilities)
        val activePreview = registry.activePreview(state, capabilities)
        val leadingActions = registry.toolbarActions(ComposerActionSlot.LEADING, state, capabilities)
        val trailingActions = registry.toolbarActions(ComposerActionSlot.TRAILING, state, capabilities)
        val activePrimaryAction = registry.activePrimaryAction(state, capabilities)
        val suggestions = registry.visibleSuggestions(capabilities)
        val activePanel = registry.activePanel(state, capabilities)

        val hasLivePreviewStrip =
            activePreview != null && activePreview.mode == ComposerPreviewMode.LIVE_STRIP
        val hasInlinePreview =
            activePreview != null &&
                activePreview.mode == ComposerPreviewMode.INLINE_TOGGLE &&
                state.isPreviewOpen
        val hasUpperSection =
            activeBanner != null || hasLivePreviewStrip || visibleTrays.isNotEmpty()

        val cardCornerRadius by animateDpAsState(
            targetValue = if (hasUpperSection) style.expandedCornerRadius else style.collapsedCornerRadius,
            animationSpec = tween(180),
            label = "ComposerCardCornerRadius",
        )
        val cardBorderColor by animateColorAsState(
            targetValue =
                if (hasUpperSection || state.draft.isNotEmpty) {
                    style.focusedBorderColor
                } else {
                    style.borderColor
                },
            animationSpec = tween(180),
            label = "ComposerCardBorderColor",
        )

        val lastBannerHolder = remember { LastValueHolder<ComposerContextBanner?>(null) }
        if (activeBanner != null) {
            lastBannerHolder.value = activeBanner
        }

        Column(modifier = modifier.fillMaxWidth()) {
            // 1. Suggestions docked directly above the unified card (e.g. @mentions)
            suggestions.forEach { plugin ->
                val isVisible = plugin.rememberVisible(state)
                AnimatedVisibility(
                    visible = isVisible,
                    enter = fadeIn(tween(120)) + expandVertically(expandFrom = Alignment.Bottom, animationSpec = tween(150)),
                    exit = fadeOut(tween(90)) + shrinkVertically(shrinkTowards = Alignment.Bottom, animationSpec = tween(120)),
                ) {
                    plugin.Content(state = state, style = style, modifier = Modifier.fillMaxWidth())
                }
            }

            // 2. Mode Slot: smoothly morphs between default unified card and full-bar modes (e.g. Locked Voice)
            Box(modifier = Modifier.fillMaxWidth()) {
                AnimatedContent(
                    targetState = activeMode,
                    transitionSpec = {
                        (fadeIn(tween(140)) togetherWith fadeOut(tween(100)))
                            .using(SizeTransform(clip = false) { _, _ -> spring(stiffness = Spring.StiffnessMediumLow) })
                    },
                    contentKey = { it?.id ?: "__default__" },
                    label = "ComposerModeTransition",
                ) { mode ->
                    if (mode != null) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = style.minInputRowHeight + style.verticalPadding * 2),
                            contentAlignment = Alignment.Center,
                        ) {
                            mode.Content(state = state, style = style, modifier = Modifier.fillMaxWidth())
                        }
                    } else {
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        horizontal = style.horizontalPadding,
                                        vertical = style.verticalPadding,
                                    ),
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            // UNIFIED CONNECTED COMPOSER CARD
                            Surface(
                                shape = RoundedCornerShape(cardCornerRadius),
                                color = style.fieldBg,
                                border = BorderStroke(0.6.dp, cardBorderColor),
                                tonalElevation = 2.dp,
                                shadowElevation = 1.dp,
                                modifier = Modifier.weight(1f),
                            ) {
                                Column(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(cardCornerRadius)),
                                ) {
                                    // 2a. Integrated Context Header (Edit / Reply / Processing)
                                    AnimatedContent(
                                        targetState = activeBanner,
                                        transitionSpec = {
                                            (fadeIn(tween(140)) + expandVertically(expandFrom = Alignment.Top, animationSpec = tween(160)))
                                                .togetherWith(
                                                    fadeOut(tween(90)) + shrinkVertically(shrinkTowards = Alignment.Top, animationSpec = tween(120)),
                                                ).using(SizeTransform(clip = true) { _, _ -> tween(160) })
                                        },
                                        contentKey = { it?.slotKey ?: "__none__" },
                                        label = "ComposerContextHeader",
                                    ) { banner ->
                                        if (banner != null) {
                                            Column(
                                                modifier =
                                                    Modifier
                                                        .fillMaxWidth()
                                                        .background(style.headerBg),
                                            ) {
                                                banner.Content(
                                                    style = style,
                                                    onDismiss = {
                                                        when {
                                                            state.isEditing && banner.slotKey.startsWith("edit") -> state.cancelEdit()
                                                            banner.slotKey.startsWith("reply") -> state.dismissReply()
                                                            banner.slotKey.startsWith("processing") ->
                                                                state.processingStatus?.onCancel?.invoke()
                                                        }
                                                    },
                                                    modifier = Modifier.fillMaxWidth(),
                                                )
                                                HorizontalDivider(thickness = 0.5.dp, color = style.dividerColor)
                                            }
                                        }
                                    }

                                    // 2b. Collapsible Live Markdown Preview Strip (above editor)
                                    AnimatedVisibility(
                                        visible = hasLivePreviewStrip,
                                        enter = fadeIn(tween(120)) + expandVertically(expandFrom = Alignment.Top, animationSpec = tween(150)),
                                        exit = fadeOut(tween(90)) + shrinkVertically(shrinkTowards = Alignment.Top, animationSpec = tween(120)),
                                    ) {
                                        activePreview?.let { preview ->
                                            Column(modifier = Modifier.fillMaxWidth()) {
                                                preview.Content(
                                                    state = state,
                                                    style = style,
                                                    onToggleCollapse = { state.togglePreview() },
                                                    modifier = Modifier.fillMaxWidth(),
                                                )
                                                HorizontalDivider(thickness = 0.5.dp, color = style.dividerColor)
                                            }
                                        }
                                    }

                                    // 2c. Expandable Formatting Trays (e.g. Markdown bar)
                                    visibleTrays.forEach { tray ->
                                        Column(modifier = Modifier.fillMaxWidth()) {
                                            tray.Content(state = state, style = style, modifier = Modifier.fillMaxWidth())
                                            HorizontalDivider(thickness = 0.5.dp, color = style.dividerColor)
                                        }
                                    }

                                    // 2d. Core Input Row
                                    Row(
                                        verticalAlignment = Alignment.Bottom,
                                        modifier =
                                            Modifier
                                                .fillMaxWidth()
                                                .defaultMinSize(minHeight = style.minInputRowHeight),
                                    ) {
                                        if (leadingActions.isNotEmpty()) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier =
                                                    Modifier
                                                        .defaultMinSize(minHeight = style.minInputRowHeight)
                                                        .padding(start = 4.dp),
                                            ) {
                                                leadingActions.forEach { action ->
                                                    action.Content(state = state, style = style)
                                                }
                                            }
                                        }
                                        Box(
                                            modifier =
                                                Modifier
                                                    .weight(1f)
                                                    .defaultMinSize(minHeight = style.minInputRowHeight),
                                            contentAlignment = Alignment.CenterStart,
                                        ) {
                                            if (hasInlinePreview) {
                                                activePreview.Content(
                                                    state = state,
                                                    style = style,
                                                    onToggleCollapse = { state.updatePreviewOpen(false) },
                                                    modifier =
                                                        Modifier
                                                            .fillMaxWidth()
                                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                                )
                                            } else {
                                                editorSlot(Modifier.fillMaxWidth())
                                            }
                                        }
                                        if (trailingActions.isNotEmpty()) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier =
                                                    Modifier
                                                        .defaultMinSize(minHeight = style.minInputRowHeight)
                                                        .padding(end = 6.dp),
                                            ) {
                                                trailingActions.forEach { action ->
                                                    action.Content(state = state, style = style)
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // 2e. Fixed-Size Primary Action Button (Mic / Send / Save Edit)
                            if (activePrimaryAction != null) {
                                Box(
                                    modifier =
                                        Modifier
                                            .padding(bottom = (style.minInputRowHeight - style.primaryActionSize) / 2)
                                            .size(style.primaryActionSize),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    AnimatedContent(
                                        targetState = activePrimaryAction,
                                        transitionSpec = {
                                            (fadeIn(tween(130)) + scaleIn(initialScale = 0.82f, animationSpec = tween(130)))
                                                .togetherWith(
                                                    fadeOut(tween(90)) + scaleOut(targetScale = 0.82f, animationSpec = tween(90)),
                                                )
                                        },
                                        contentKey = { it.transitionKey },
                                        label = "ComposerPrimaryActionMorph",
                                    ) { action ->
                                        action.Content(state = state, style = style)
                                    }
                                }
                            }
                        }
                    }
                }

                // Mode overlay (e.g., hold-to-record slide-to-cancel bar)
                registry.modePlugins.forEach { modePlugin ->
                    if (capabilities.isAllowed(modePlugin.requiredCapability)) {
                        modePlugin.Overlay(
                            state = state,
                            style = style,
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )
                    }
                }
            }

            // 3. Unified Tabbed Bottom Panel Container (IME-height-matched on Android)
            val density = LocalDensity.current
            val panelTargetHeightDp =
                with(density) {
                    val px =
                        state.resolvePanelHeightPx(
                            defaultPx = style.defaultPanelHeight.roundToPx(),
                            minPx = style.minPanelHeight.roundToPx(),
                            maxPx = style.maxPanelHeight.roundToPx(),
                        )
                    px.toDp()
                }
            val effectiveBottomSpaceDp =
                if (useImeMatchedPanelContainer) {
                    val imeDp = with(density) { state.currentImeBottomPx.toDp() }
                    when {
                        activePanel != null && activeMode == null -> maxOf(panelTargetHeightDp, imeDp)
                        else -> imeDp
                    }
                } else {
                    if (activePanel != null && activeMode == null) panelTargetHeightDp else 0.dp
                }

            val showPanel = activePanel != null && activeMode == null
            if (showPanel && activePanel != null) {
                val groupedPanels = registry.panelsInGroup(activePanel.tabGroup, capabilities)
                val panelModifier =
                    Modifier
                        .fillMaxWidth()
                        .height(effectiveBottomSpaceDp)
                        .let { mod ->
                            activePanel.testTag?.let { mod.testTag(it) } ?: mod
                        }
                Surface(
                    color = style.fieldBg,
                    tonalElevation = 2.dp,
                    modifier = panelModifier,
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        HorizontalDivider(thickness = 0.5.dp, color = style.dividerColor)
                        // Shared Tabbed Panel Header
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            if (groupedPanels.size > 1) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    groupedPanels.forEach { tabPanel ->
                                        val isSelected = tabPanel.id == activePanel.id
                                        Surface(
                                            onClick = { state.openPanel(tabPanel.id) },
                                            shape = RoundedCornerShape(999.dp),
                                            color =
                                                if (isSelected) {
                                                    style.accentColor.copy(alpha = 0.14f)
                                                } else {
                                                    Color.Transparent
                                                },
                                            modifier = Modifier.clip(RoundedCornerShape(999.dp)),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            ) {
                                                Icon(
                                                    imageVector = if (isSelected) tabPanel.activeIcon else tabPanel.icon,
                                                    contentDescription = null,
                                                    tint = if (isSelected) style.accentColor else style.metaColor,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                                Text(
                                                    text = tabPanel.tabLabel,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                                    color = if (isSelected) style.accentColor else style.metaColor,
                                                )
                                            }
                                        }
                                    }
                                }
                            } else {
                                Text(
                                    text = activePanel.tabLabel,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = style.metaColor,
                                    modifier = Modifier.padding(horizontal = 4.dp),
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                activePanel.HeaderActions(state = state, style = style)
                            }
                        }

                        // Crossfade inside the locked container height -> zero vertical jump
                        Crossfade(
                            targetState = activePanel,
                            animationSpec = tween(140),
                            label = "ComposerPanelTabCrossfade",
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        ) { panel ->
                            panel.Content(
                                state = state,
                                style = style,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            } else if (useImeMatchedPanelContainer && effectiveBottomSpaceDp > 0.dp) {
                Spacer(modifier = Modifier.height(effectiveBottomSpaceDp))
            }
        }
    }
}

private class LastValueHolder<T>(
    var value: T,
)
