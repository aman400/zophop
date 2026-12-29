package dev.zophop.domain.engine.executors

import dev.zophop.domain.engine.plugin.CoreEngineNodesModule
import dev.zophop.plugin.api.NodeExecutor

object AndroidCoreExecutorFactory {
    @JvmStatic
    fun createExecutor(typeId: String): NodeExecutor? =
        when {
            typeId == CoreEngineNodesModule.SEND_NOTIFICATION_ACTION ||
                typeId.endsWith(".${CoreEngineNodesModule.SEND_NOTIFICATION_ACTION}") -> SendNotificationExecutor()
            typeId == CoreEngineNodesModule.COMPANION_NOTIFICATION_ACTION ||
                typeId.endsWith(".${CoreEngineNodesModule.COMPANION_NOTIFICATION_ACTION}") -> CompanionNotificationExecutor()
            typeId == CoreEngineNodesModule.VPN_CHECK ||
                typeId.endsWith(".${CoreEngineNodesModule.VPN_CHECK}") -> VpnCheckExecutor()
            typeId == CoreEngineNodesModule.GPS_CHECK ||
                typeId.endsWith(".${CoreEngineNodesModule.GPS_CHECK}") -> GpsCheckExecutor()
            typeId == CoreEngineNodesModule.INTERNET_CHECK ||
                typeId.endsWith(".${CoreEngineNodesModule.INTERNET_CHECK}") -> InternetCheckExecutor()
            typeId == CoreEngineNodesModule.BLUETOOTH_CHECK ||
                typeId.endsWith(".${CoreEngineNodesModule.BLUETOOTH_CHECK}") -> BluetoothCheckExecutor()
            typeId == CoreEngineNodesModule.SIM_CHECK ||
                typeId.endsWith(".${CoreEngineNodesModule.SIM_CHECK}") -> SimCheckExecutor()
            typeId == CoreEngineNodesModule.BATTERY_CHECK ||
                typeId.endsWith(".${CoreEngineNodesModule.BATTERY_CHECK}") -> BatteryCheckExecutor()
            else -> null
        }
}
