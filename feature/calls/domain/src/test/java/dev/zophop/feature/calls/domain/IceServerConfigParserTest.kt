package dev.zophop.feature.calls.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IceServerConfigParserTest {
    @Test
    fun validate_acceptsStandardStunAndTurnUris() {
        val result =
            IceServerConfigParser.validate(
                stunUrlsRaw = "stun:stun.l.google.com:19302, stuns:stun.example.org:5349",
                turnUrlRaw = "turn:turn.example.com:3478?transport=udp, turns:turn.example.com:5349?transport=tcp",
            )
        assertTrue(result.isValid)
        assertTrue(result.invalidUrls.isEmpty())
    }

    @Test
    fun validate_rejectsInvalidSchemesAndMalformedUris() {
        val badStun =
            IceServerConfigParser.validate(
                stunUrlsRaw = "https://stun.example.com",
                turnUrlRaw = "",
            )
        assertFalse(badStun.isValid)
        assertEquals(listOf("https://stun.example.com"), badStun.invalidUrls)

        val badTurn =
            IceServerConfigParser.validate(
                stunUrlsRaw = "stun:stun.l.google.com:19302",
                turnUrlRaw = "turn://missing-opaque",
            )
        assertFalse(badTurn.isValid)
        assertEquals(listOf("turn://missing-opaque"), badTurn.invalidUrls)
    }

    @Test
    fun buildIceConfig_respectsEnabledAndForceRelayRequiresValidTurn() {
        val disabled =
            IceServerConfigParser.buildIceConfig(
                enabled = false,
                stunUrlsRaw = "stun:stun.l.google.com:19302",
                turnUrlRaw = "turn:relay.example.com:3478",
                turnUsername = "alice",
                turnPassword = "secret",
                forceRelay = true,
            )
        assertTrue(disabled.iceServers.isEmpty())
        assertFalse(disabled.forceRelay)

        val stunOnly =
            IceServerConfigParser.buildIceConfig(
                enabled = true,
                stunUrlsRaw = "stun:stun.l.google.com:19302",
                turnUrlRaw = "",
                turnUsername = "",
                turnPassword = "",
                forceRelay = true,
            )
        assertEquals(1, stunOnly.iceServers.size)
        assertFalse(stunOnly.forceRelay)

        val withTurn =
            IceServerConfigParser.buildIceConfig(
                enabled = true,
                stunUrlsRaw = "stun:stun.l.google.com:19302",
                turnUrlRaw = "turns:turn.example.com:5349?transport=tcp",
                turnUsername = "user1",
                turnPassword = "pw1",
                forceRelay = true,
            )
        assertEquals(2, withTurn.iceServers.size)
        assertEquals("user1", withTurn.iceServers[1].username)
        assertEquals("pw1", withTurn.iceServers[1].credential)
        assertTrue(withTurn.forceRelay)
    }

    @Test
    fun callIceServer_toString_redactsCredential() {
        val server =
            CallIceServer(
                urls = listOf("turns:turn.example.com:5349?transport=tcp"),
                username = "zophop",
                credential = "super-secret-turn-pass",
            )
        val rendered = server.toString()
        assertFalse(rendered.contains("super-secret-turn-pass"))
        assertTrue(rendered.contains("***"))
    }
}
