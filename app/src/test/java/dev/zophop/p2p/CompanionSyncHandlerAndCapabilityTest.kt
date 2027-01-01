package dev.zophop.p2p

import dev.zophop.p2p.handlers.CompanionSyncHandler
import dev.zophop.plugin.api.miniapp.MiniAppRegistry
import dev.zophop.plugin.appointments.AppointmentsMiniAppPlugin
import dev.zophop.plugin.immich.ImmichMiniAppPlugin
import dev.zophop.plugin.p2p.CompanionCapability
import dev.zophop.plugin.periods.PeriodsMiniAppPlugin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanionSyncHandlerAndCapabilityTest {
    @Test
    fun parseCapabilitiesFiltersUnknownValuesAndHandlesMalformedJson() {
        assertTrue(CompanionSyncHandler.parseCapabilities("").isEmpty())
        assertTrue(CompanionSyncHandler.parseCapabilities("not-json").isEmpty())

        val parsed =
            CompanionSyncHandler.parseCapabilities(
                """["${CompanionCapability.CHAT_READ}","UNKNOWN_CAP","${CompanionCapability.CALL_CONTROL}"]""",
            )
        assertEquals(setOf(CompanionCapability.CHAT_READ, CompanionCapability.CALL_CONTROL), parsed)
    }

    @Test
    fun requireCapAllowsPresentCapabilityAndThrowsSecurityExceptionWhenMissing() {
        val caps = setOf(CompanionCapability.CHAT_READ, CompanionCapability.MEDIA_SYNC)
        CompanionSyncHandler.requireCap(caps, CompanionCapability.CHAT_READ)

        assertThrows(SecurityException::class.java) {
            CompanionSyncHandler.requireCap(caps, CompanionCapability.CHAT_SEND)
        }
    }

    @Test
    fun miniAppGranularPermissionsAreRecognizedAndPeriodsDefaultsOff() {
        MiniAppRegistry.register(PeriodsMiniAppPlugin)
        MiniAppRegistry.register(AppointmentsMiniAppPlugin)
        MiniAppRegistry.register(ImmichMiniAppPlugin)

        val parsed =
            CompanionSyncHandler.parseCapabilities(
                """["${CompanionCapability.APPS_VIEW}","${PeriodsMiniAppPlugin.CAP_PERIODS_VIEW}","${AppointmentsMiniAppPlugin.CAP_EVENTS_MANAGE}","${ImmichMiniAppPlugin.CAP_IMMICH_BROWSE}"]""",
            )
        assertEquals(
            setOf(
                CompanionCapability.APPS_VIEW,
                PeriodsMiniAppPlugin.CAP_PERIODS_VIEW,
                AppointmentsMiniAppPlugin.CAP_EVENTS_MANAGE,
                ImmichMiniAppPlugin.CAP_IMMICH_BROWSE,
            ),
            parsed,
        )
        assertTrue(CompanionCapability.APPS_VIEW in CompanionCapability.DEFAULT_CAPABILITIES)
        assertTrue(AppointmentsMiniAppPlugin.CAP_EVENTS_VIEW in CompanionCapability.DEFAULT_CAPABILITIES)
        assertTrue(ImmichMiniAppPlugin.CAP_IMMICH_BROWSE in CompanionCapability.DEFAULT_CAPABILITIES)
        assertFalse(PeriodsMiniAppPlugin.CAP_PERIODS_VIEW in CompanionCapability.DEFAULT_CAPABILITIES)
        assertFalse(PeriodsMiniAppPlugin.CAP_PERIODS_LOG in CompanionCapability.DEFAULT_CAPABILITIES)
        assertFalse(PeriodsMiniAppPlugin.CAP_PERIODS_SHARE in CompanionCapability.DEFAULT_CAPABILITIES)
    }
}
