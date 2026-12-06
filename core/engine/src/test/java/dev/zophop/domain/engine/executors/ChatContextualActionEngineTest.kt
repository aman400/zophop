package dev.zophop.domain.engine.executors

import dev.zophop.data.ChatDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatContextualActionEngineTest {
    @Test
    fun extractFastActions_bankOtpWithAmountCardAndHelpline_extractsOtpOnlyWithoutFalseContact() {
        val body =
            "Rs 1,250.00 debited from A/c XX4321 on 2026-12-06. " +
                "Your OTP is 482910. Valid for 10 mins. Call 1800-202-6161 if unauthorized."

        val actions =
            ChatContextualActionEngine.extractFastActions(
                body = body,
                sender = "HDFCBK",
                direction = ChatDirection.INCOMING,
            )

        assertEquals(1, actions.size)
        val otpAction = actions.first()
        assertEquals(ChatContextualActionType.COPY_OTP, otpAction.type)
        assertEquals("Copy OTP 482910", otpAction.label)
        assertEquals("482910", otpAction.primaryValue)
    }

    @Test
    fun extractFastActions_googlePrefixedAndHyphenatedOtps_extractNormalizedCode() {
        val googleActions =
            ChatContextualActionEngine.extractFastActions(
                body = "G-904312 is your Google verification code.",
            )
        assertEquals(ChatContextualActionType.COPY_OTP, googleActions.first().type)
        assertEquals("904312", googleActions.first().primaryValue)

        val hyphenActions =
            ChatContextualActionEngine.extractFastActions(
                body = "Use login code 741-852 to verify your sign-in.",
            )
        assertEquals(ChatContextualActionType.COPY_OTP, hyphenActions.first().type)
        assertEquals("741852", hyphenActions.first().primaryValue)
    }

    @Test
    fun extractFastActions_orderIdAmountAndPincodeWithoutOtpCue_doesNotExtractOtp() {
        val actions =
            ChatContextualActionEngine.extractFastActions(
                body = "Order #982341 confirmed for Rs 5499. Delivery to pincode 560001.",
            )

        assertTrue(actions.none { it.type == ChatContextualActionType.COPY_OTP })
    }

    @Test
    fun extractFastActions_coordinatesAndMapsLinks_extractOpenMapsWithoutDuplicateOpenLink() {
        val coordActions =
            ChatContextualActionEngine.extractFastActions(
                body = "Current GPS fix: 12.971599, 77.594566 near office.",
            )
        val coordMaps = coordActions.firstOrNull { it.type == ChatContextualActionType.OPEN_MAPS }
        assertNotNull(coordMaps)
        assertEquals("geo:12.971599,77.594566?q=12.971599,77.594566", coordMaps?.payload?.get("geoUri"))

        val urlActions =
            ChatContextualActionEngine.extractFastActions(
                body = "Meet me here: https://maps.google.com/?q=12.9716,77.5946",
            )
        assertEquals(1, urlActions.size)
        assertEquals(ChatContextualActionType.OPEN_MAPS, urlActions.first().type)
        assertFalse(urlActions.any { it.type == ChatContextualActionType.OPEN_LINK })
    }

    @Test
    fun extractFastActions_explicitAndStreetAddresses_extractOpenMaps() {
        val explicit =
            ChatContextualActionEngine.extractFastActions(
                body = "Parcel update\nAddress: 221B Baker Street, London",
            )
        val explicitMaps = explicit.firstOrNull { it.type == ChatContextualActionType.OPEN_MAPS }
        assertNotNull(explicitMaps)
        assertEquals("221B Baker Street, London", explicitMaps?.primaryValue)
        assertTrue(explicitMaps?.payload?.get("geoUri").orEmpty().startsWith("geo:0,0?q="))

        val street =
            ChatContextualActionEngine.extractFastActions(
                body = "Come by 1600 Amphitheatre Parkway, Mountain View at noon.",
            )
        assertTrue(street.any { it.type == ChatContextualActionType.OPEN_MAPS })
    }

    @Test
    fun extractFastActions_contactSharingMessages_extractSaveContactWithDetails() {
        val structured =
            ChatContextualActionEngine.extractFastActions(
                body =
                    """
                    Name: Anita Sharma
                    Company: Acme Corp
                    Phone: +91 98765 43210
                    Email: anita@acme.example
                    """.trimIndent(),
            )
        val structuredContact = structured.firstOrNull { it.type == ChatContextualActionType.SAVE_CONTACT }
        assertNotNull(structuredContact)
        assertEquals("Save Anita Sharma", structuredContact?.label)
        assertEquals("Anita Sharma", structuredContact?.payload?.get("name"))
        assertEquals("+91 98765 43210", structuredContact?.payload?.get("phone"))
        assertEquals("anita@acme.example", structuredContact?.payload?.get("email"))
        assertEquals("Acme Corp", structuredContact?.payload?.get("company"))

        val conversational =
            ChatContextualActionEngine.extractFastActions(
                body = "Reach Priya Nair at +1-415-555-0192 or priya@example.com",
            )
        val convoContact = conversational.firstOrNull { it.type == ChatContextualActionType.SAVE_CONTACT }
        assertNotNull(convoContact)
        assertEquals("Priya Nair", convoContact?.payload?.get("name"))
        assertEquals("+1-415-555-0192", convoContact?.payload?.get("phone"))
    }

    @Test
    fun extractFastActions_eventAndWebLink_extractCalendarEventAndOpenLink() {
        val actions =
            ChatContextualActionEngine.extractFastActions(
                body = "Team sync meeting scheduled on 2026-12-20 at 14:30. Notes: https://zophop.dev/docs",
            )

        val calAction = actions.firstOrNull { it.type == ChatContextualActionType.ADD_CALENDAR_EVENT }
        assertNotNull(calAction)
        assertEquals("Add Event", calAction?.label)
        assertTrue((calAction?.payload?.get("beginMillis")?.toLongOrNull() ?: 0L) > 0L)

        val linkAction = actions.firstOrNull { it.type == ChatContextualActionType.OPEN_LINK }
        assertNotNull(linkAction)
        assertEquals("https://zophop.dev/docs", linkAction?.primaryValue)
    }
}
