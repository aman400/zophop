package dev.zophop.ui.workflows

import dev.zophop.core.ui.workflows.NodeConfigValidatorCommon
import dev.zophop.domain.engine.plugin.BuiltInPluginRegistry
import dev.zophop.domain.model.AppJson
import dev.zophop.plugin.api.NodePluginManifest

object NodeConfigValidator {
    fun validateNodeConfig(
        nodeType: String,
        config: Map<String, String>,
        manifest: NodePluginManifest? = null,
    ): String? =
        NodeConfigValidatorCommon.validateNodeConfig(
            nodeType = nodeType,
            config = config,
            manifest = manifest,
            pluginValidator = { type, cfg ->
                BuiltInPluginRegistry.validateConfig(type, AppJson.encodeToString(cfg))
            },
        )
}
