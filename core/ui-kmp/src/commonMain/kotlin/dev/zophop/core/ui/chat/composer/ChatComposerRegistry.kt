package dev.zophop.core.ui.chat.composer

import androidx.compose.runtime.Stable

/**
 * Priority-ordered, capability-gated registry of modular composer plugins.
 * Mirrors [dev.zophop.core.ui.chat.widgets.ChatBubbleWidgetRegistry].
 */
@Stable
class ChatComposerRegistry(
    bannerProviders: List<ComposerContextBannerProvider> = emptyList(),
    modePlugins: List<ComposerModePlugin> = emptyList(),
    panelPlugins: List<ComposerPanelPlugin> = emptyList(),
    trayPlugins: List<ComposerTrayPlugin> = emptyList(),
    previewPlugins: List<ComposerPreviewPlugin> = emptyList(),
    suggestionPlugins: List<ComposerSuggestionPlugin> = emptyList(),
    toolbarActions: List<ComposerToolbarAction> = emptyList(),
    primaryActions: List<ComposerPrimaryAction> = emptyList(),
    textPlugins: List<ComposerTextPlugin> = emptyList(),
    contentIntakes: List<ComposerContentIntake> = emptyList(),
) {
    val bannerProviders: List<ComposerContextBannerProvider> = bannerProviders.sortedByDescending { it.priority }
    val modePlugins: List<ComposerModePlugin> = modePlugins.sortedByDescending { it.priority }
    val panelPlugins: List<ComposerPanelPlugin> = panelPlugins.sortedByDescending { it.priority }
    val trayPlugins: List<ComposerTrayPlugin> = trayPlugins.sortedByDescending { it.priority }
    val previewPlugins: List<ComposerPreviewPlugin> = previewPlugins.sortedByDescending { it.priority }
    val suggestionPlugins: List<ComposerSuggestionPlugin> = suggestionPlugins.sortedByDescending { it.priority }
    val toolbarActions: List<ComposerToolbarAction> = toolbarActions.sortedByDescending { it.priority }
    val primaryActions: List<ComposerPrimaryAction> = primaryActions.sortedByDescending { it.priority }
    val textPlugins: List<ComposerTextPlugin> = textPlugins.sortedByDescending { it.priority }
    val contentIntakes: List<ComposerContentIntake> = contentIntakes.sortedByDescending { it.priority }

    fun activeBanner(
        state: ChatComposerState,
        capabilities: ChatComposerCapabilities,
    ): ComposerContextBanner? {
        for (provider in bannerProviders) {
            if (!capabilities.isAllowed(provider.requiredCapability)) continue
            provider.resolve(state)?.let { return it }
        }
        return null
    }

    fun activeMode(
        state: ChatComposerState,
        capabilities: ChatComposerCapabilities,
    ): ComposerModePlugin? =
        modePlugins.firstOrNull {
            capabilities.isAllowed(it.requiredCapability) && it.isActive(state)
        }

    fun activePanel(
        state: ChatComposerState,
        capabilities: ChatComposerCapabilities,
    ): ComposerPanelPlugin? {
        val activeId = state.activePanelId ?: return null
        return panelPlugins.firstOrNull {
            it.id == activeId && capabilities.isAllowed(it.requiredCapability)
        }
    }

    fun panelsInGroup(
        tabGroup: String?,
        capabilities: ChatComposerCapabilities,
    ): List<ComposerPanelPlugin> {
        if (tabGroup == null) return emptyList()
        return panelPlugins.filter {
            it.tabGroup == tabGroup && capabilities.isAllowed(it.requiredCapability)
        }
    }

    fun visibleTrays(
        state: ChatComposerState,
        capabilities: ChatComposerCapabilities,
    ): List<ComposerTrayPlugin> =
        trayPlugins.filter {
            capabilities.isAllowed(it.requiredCapability) && it.isVisible(state)
        }

    fun activePreview(
        state: ChatComposerState,
        capabilities: ChatComposerCapabilities,
    ): ComposerPreviewPlugin? =
        previewPlugins.firstOrNull {
            capabilities.isAllowed(it.requiredCapability) && it.isVisible(state)
        }

    fun visibleSuggestions(capabilities: ChatComposerCapabilities): List<ComposerSuggestionPlugin> =
        suggestionPlugins.filter { capabilities.isAllowed(it.requiredCapability) }

    fun toolbarActions(
        slot: ComposerActionSlot,
        state: ChatComposerState,
        capabilities: ChatComposerCapabilities,
    ): List<ComposerToolbarAction> =
        toolbarActions.filter {
            it.slot == slot && capabilities.isAllowed(it.requiredCapability) && it.isVisible(state)
        }

    fun activePrimaryAction(
        state: ChatComposerState,
        capabilities: ChatComposerCapabilities,
    ): ComposerPrimaryAction? =
        primaryActions.firstOrNull {
            capabilities.isAllowed(it.requiredCapability) && it.isActive(state)
        }

    fun allowedTextPlugins(capabilities: ChatComposerCapabilities): List<ComposerTextPlugin> =
        textPlugins.filter { capabilities.isAllowed(it.requiredCapability) }

    fun acceptsMimeType(
        mimeType: String,
        capabilities: ChatComposerCapabilities,
    ): Boolean =
        contentIntakes.any {
            capabilities.isAllowed(it.requiredCapability) && it.acceptsMimeType(mimeType)
        }
}
