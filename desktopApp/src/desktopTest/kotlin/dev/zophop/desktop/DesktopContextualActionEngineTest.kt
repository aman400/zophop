package dev.zophop.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopContextualActionEngineTest {
    @Test
    fun bankOtpExtractsCodeWithoutFalseContact() {
        val actions =
            DesktopContextualActionEngine.extractFastActions(
                body = "Your OTP for Rs. 1,499 transaction on card XX4821 is 639204. Valid for 10 mins. Helpline: 1800-123-4567.",
            )
        val otp = actions.firstOrNull { it.type == DesktopContextualActionType.COPY_OTP }
        assertNotNull(otp)
        assertEquals("639204", otp!!.primaryValue)
        assertFalse(actions.any { it.type == DesktopContextualActionType.SAVE_CONTACT })
    }

    @Test
    fun googleAndHyphenatedOtpsNormalizeCode() {
        val g = DesktopContextualActionEngine.extractFastActions("G-482910 is your Google verification code.")
        assertEquals("482910", g.firstOrNull()?.primaryValue)

        val h = DesktopContextualActionEngine.extractFastActions("Your sign-in code is 123-456.")
        assertEquals("123456", h.firstOrNull()?.primaryValue)
    }

    @Test
    fun orderIdAndAmountWithoutOtpCueDoNotExtractOtp() {
        val actions =
            DesktopContextualActionEngine.extractFastActions(
                body = "Order #998877 for Rs. 2499 delivered to pincode 560001.",
            )
        assertTrue(actions.none { it.type == DesktopContextualActionType.COPY_OTP })
    }

    @Test
    fun mapsCoordinatesUrlsAndAddressesWork() {
        val coords = DesktopContextualActionEngine.extractFastActions("Meet here: 12.9716, 77.5946")
        assertTrue(coords.any { it.type == DesktopContextualActionType.OPEN_MAPS })

        val gmaps = DesktopContextualActionEngine.extractFastActions("https://maps.google.com/?q=12.97,77.59")
        assertEquals(DesktopContextualActionType.OPEN_MAPS, gmaps.firstOrNull()?.type)
        assertFalse(gmaps.any { it.type == DesktopContextualActionType.OPEN_LINK })

        val street = DesktopContextualActionEngine.extractFastActions("Address: 221B Baker Street, London")
        assertTrue(street.any { it.type == DesktopContextualActionType.OPEN_MAPS })
    }

    @Test
    fun linksAndCalendarEventsExtractProperly() {
        val actions =
            DesktopContextualActionEngine.extractFastActions(
                body = "Team meeting scheduled on 2026-12-22 14:30. Join at https://example.com/meet.",
            )
        assertTrue(actions.any { it.type == DesktopContextualActionType.ADD_CALENDAR_EVENT })
        val link = actions.firstOrNull { it.type == DesktopContextualActionType.OPEN_LINK }
        assertNotNull(link)
        assertEquals("https://example.com/meet", link!!.primaryValue)
        assertEquals("example.com", link.payload["host"])
    }
}
