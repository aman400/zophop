package dev.zophop.p2p

import dev.zophop.p2p.handlers.CompanionSyncHandler
import dev.zophop.plugin.p2p.CompanionCapability
import org.junit.Assert.assertEquals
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
}
