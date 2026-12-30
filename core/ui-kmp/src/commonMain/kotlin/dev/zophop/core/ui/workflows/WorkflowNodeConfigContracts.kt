package dev.zophop.core.ui.workflows

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import dev.zophop.domain.model.Credential
import dev.zophop.plugin.api.ConfigFieldSpec
import dev.zophop.plugin.api.NodePluginManifest

/**
 * Scoped host state and callbacks provided once at the root of a node configuration editor.
 */
@Immutable
data class NodeConfigHost(
    val configStateMap: Map<String, String> = emptyMap(),
    val availableVariables: List<String> = emptyList(),
    val selectedCredential: Credential? = null,
    val isLockEnabled: Boolean = false,
    val companionDevices: List<Pair<String, String>> = emptyList(),
    val onFieldChange: (key: String, value: String) -> Unit = { _, _ -> },
    val onOpenCurlImport: () -> Unit = {},
    val onRequestPostNotifications: () -> Unit = {},
)

val LocalNodeConfigHost = compositionLocalOf { NodeConfigHost() }

/**
 * Self-contained widget for rendering a single [ConfigFieldSpec] in node config.
 */
@Stable
interface NodeConfigFieldWidget {
    val field: ConfigFieldSpec

    @Composable
    fun Content(
        currentValue: String,
        onValueChange: (String) -> Unit,
        modifier: Modifier = Modifier,
    )
}

fun interface NodeConfigFieldFactory {
    fun create(field: ConfigFieldSpec): NodeConfigFieldWidget?
}

@Stable
class NodeConfigFieldRegistry(
    private val factories: List<NodeConfigFieldFactory>,
    private val fallbackFactory: NodeConfigFieldFactory,
) {
    fun resolve(field: ConfigFieldSpec): NodeConfigFieldWidget {
        for (factory in factories) {
            factory.create(field)?.let { return it }
        }
        return fallbackFactory.create(field)
            ?: error("Fallback NodeConfigFieldFactory returned null for field ${field.key}")
    }
}

/**
 * Self-contained widget for a workflow node type's configuration UI.
 */
@Stable
interface NodeConfigWidget {
    val nodeType: String
    val supportsCurlImport: Boolean get() = false

    @Composable
    fun TopBanners(
        hasResolvedManifest: Boolean,
        pluginManifest: NodePluginManifest?,
    ) = Unit

    @Composable
    fun Content(
        pluginManifest: NodePluginManifest?,
        modifier: Modifier = Modifier,
    )
}

fun interface NodeConfigWidgetFactory {
    fun create(
        nodeType: String,
        pluginManifest: NodePluginManifest?,
    ): NodeConfigWidget?
}

@Stable
class NodeConfigWidgetRegistry(
    private val factories: List<NodeConfigWidgetFactory>,
    private val fallbackFactory: NodeConfigWidgetFactory,
) {
    fun resolve(
        nodeType: String,
        pluginManifest: NodePluginManifest?,
    ): NodeConfigWidget {
        for (factory in factories) {
            factory.create(nodeType, pluginManifest)?.let { return it }
        }
        return fallbackFactory.create(nodeType, pluginManifest)
            ?: error("Fallback NodeConfigWidgetFactory returned null for nodeType $nodeType")
    }
}

/**
 * Optional banner plugin rendered above node configuration fields (missing plugin, permission, error).
 */
@Stable
interface NodeConfigBannerProvider {
    val id: String
    val priority: Int get() = 0

    @Composable
    fun Content(modifier: Modifier = Modifier)
}
