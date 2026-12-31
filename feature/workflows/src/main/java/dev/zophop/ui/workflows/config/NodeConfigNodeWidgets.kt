package dev.zophop.ui.workflows.config

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import dev.zophop.plugin.api.NodePluginManifest
import dev.zophop.ui.workflows.HttpCurlImportBanner
import dev.zophop.ui.workflows.NodeConfigDynamicSchemaSections
import dev.zophop.ui.workflows.NodeConfigMissingPluginBanner
import dev.zophop.ui.workflows.NodeConfigPermissionBanner
import dev.zophop.ui.workflows.isExternalPluginMissing

@Immutable
data class HttpActionNodeConfigWidget(
    override val nodeType: String,
) : NodeConfigWidget {
    override val supportsCurlImport: Boolean get() = true

    @Composable
    override fun TopBanners(
        hasResolvedManifest: Boolean,
        pluginManifest: NodePluginManifest?,
    ) {
        val host = LocalNodeConfigHost.current
        HttpCurlImportBanner(onOpenImportDialog = host.onOpenCurlImport)
    }

    @Composable
    override fun Content(
        pluginManifest: NodePluginManifest?,
        modifier: Modifier,
    ) {
        RenderDefaultSchemaContent(pluginManifest = pluginManifest)
    }
}

@Immutable
data class ChatNotificationNodeConfigWidget(
    override val nodeType: String,
    val isChatNotifPermissionMissing: Boolean,
) : NodeConfigWidget {
    @Composable
    override fun TopBanners(
        hasResolvedManifest: Boolean,
        pluginManifest: NodePluginManifest?,
    ) {
        val host = LocalNodeConfigHost.current
        if (isChatNotifPermissionMissing) {
            NodeConfigPermissionBanner(
                permissionSummary = "Notification permission required for Chat Notification",
                onRequestPermission = host.onRequestPostNotifications,
            )
        }
    }

    @Composable
    override fun Content(
        pluginManifest: NodePluginManifest?,
        modifier: Modifier,
    ) {
        RenderDefaultSchemaContent(pluginManifest = pluginManifest)
    }
}

@Immutable
data class DefaultSchemaNodeConfigWidget(
    override val nodeType: String,
) : NodeConfigWidget {
    @Composable
    override fun TopBanners(
        hasResolvedManifest: Boolean,
        pluginManifest: NodePluginManifest?,
    ) {
        if (isExternalPluginMissing(hasResolvedManifest, pluginManifest, nodeType)) {
            NodeConfigMissingPluginBanner(nodeType = nodeType)
        }
    }

    @Composable
    override fun Content(
        pluginManifest: NodePluginManifest?,
        modifier: Modifier,
    ) {
        RenderDefaultSchemaContent(pluginManifest = pluginManifest)
    }
}

@Composable
internal fun RenderDefaultSchemaContent(pluginManifest: NodePluginManifest?) {
    val host = LocalNodeConfigHost.current
    NodeConfigDynamicSchemaSections(
        pluginManifest = pluginManifest,
        configStateMap = host.configStateMap,
        onFieldChange = host.onFieldChange,
    )
}

object DefaultNodeConfigWidgetRegistry {
    fun resolve(
        nodeType: String,
        pluginManifest: NodePluginManifest?,
        isChatNotifPermissionMissing: Boolean,
    ): NodeConfigWidget =
        NodeConfigWidgetRegistry(
            factories =
                listOf(
                    NodeConfigWidgetFactory { type, _ ->
                        if (type.contains("HTTP_ACTION", ignoreCase = true)) {
                            HttpActionNodeConfigWidget(type)
                        } else {
                            null
                        }
                    },
                    NodeConfigWidgetFactory { type, _ ->
                        if (type.contains("MESSAGE_SINK_ACTION", ignoreCase = true)) {
                            ChatNotificationNodeConfigWidget(
                                nodeType = type,
                                isChatNotifPermissionMissing = isChatNotifPermissionMissing,
                            )
                        } else {
                            null
                        }
                    },
                ),
            fallbackFactory = NodeConfigWidgetFactory { type, _ -> DefaultSchemaNodeConfigWidget(type) },
        ).resolve(nodeType, pluginManifest)
}
