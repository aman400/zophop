package dev.zophop.core.ui.preconditions

import dev.zophop.domain.model.Precondition
import kotlin.concurrent.Volatile

/**
 * Centralized metadata descriptor for a [Precondition] type so UI screens and workflow badges
 * do not need to duplicate exhaustive `when (precondition)` blocks.
 */
data class PreconditionDescriptor(
    val iconEmoji: String,
    val label: String,
)

object PreconditionDescriptorRegistry {
    @Volatile
    private var pluginDescriptorsByCheckId: Map<String, PreconditionDescriptor> = emptyMap()

    fun registerPluginDescriptor(
        checkTypeId: String,
        descriptor: PreconditionDescriptor,
    ) {
        pluginDescriptorsByCheckId = pluginDescriptorsByCheckId + (checkTypeId to descriptor)
    }

    fun unregisterPluginDescriptor(checkTypeId: String) {
        pluginDescriptorsByCheckId = pluginDescriptorsByCheckId - checkTypeId
    }

    fun resolve(precondition: Precondition): PreconditionDescriptor {
        val base =
            when (precondition) {
                is Precondition.InternetCheck -> PreconditionDescriptor("🌐", "Internet")
                is Precondition.VpnCheck -> PreconditionDescriptor("🔐", "VPN")
                is Precondition.HealthCheck -> PreconditionDescriptor("🩺", "Healthcheck")
                is Precondition.SimCheck -> PreconditionDescriptor("📱", "SIM")
                is Precondition.GpsCheck -> PreconditionDescriptor("📍", "GPS")
                is Precondition.BatteryCheck ->
                    PreconditionDescriptor("🔋", "Battery (>= ${precondition.minBatteryPercent}%)")
                is Precondition.ChainCheck -> {
                    val rawName =
                        precondition.name.ifBlank {
                            if (precondition.nodes.size == 1) precondition.nodes[0].name else "Chained"
                        }
                    PreconditionDescriptor(
                        "⛓️",
                        rawName.removePrefix("⛓️").removePrefix("🔒").removePrefix("🛡️").trim(),
                    )
                }
                is Precondition.PluginCheck ->
                    pluginDescriptorsByCheckId[precondition.checkTypeId]
                        ?: PreconditionDescriptor(
                            iconEmoji = "🧩",
                            label = precondition.name.ifBlank { precondition.checkTypeId.ifBlank { "Plugin Check" } },
                        )
            }
        return if (precondition.icon.isNotBlank()) {
            base.copy(iconEmoji = precondition.icon)
        } else {
            base
        }
    }

    fun clearPlugins() {
        pluginDescriptorsByCheckId = emptyMap()
    }
}
