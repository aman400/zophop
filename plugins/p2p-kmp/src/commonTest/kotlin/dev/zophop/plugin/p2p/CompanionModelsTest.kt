package dev.zophop.plugin.p2p

import dev.zophop.domain.model.AppJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CompanionModelsTest {
    @Test
    fun pairingPayloadCompanionUriRoundTripsAndPreservesBackwardCompatibility() {
        val companionPayload =
            P2pPairingPayload(
                peerId = "android-primary-1",
                deviceName = "Pixel 9 Pro",
                pinSha256 = "sha256/abcdef123456",
                vpnEndpoint = "https://100.64.0.10:8443",
                sharedSecret = "secret_xyz",
                pairingToken = "tok_123",
                role = P2pConstants.PAIRING_ROLE_COMPANION,
                expiresAtMs = 1_900_000_000_000L,
            )
        val uri = companionPayload.toQrUri()
        assertTrue(uri.contains("role=companion"))
        assertTrue(uri.contains("exp=1900000000000"))

        val parsed = P2pPairingPayload.parse(uri)
        assertNotNull(parsed)
        assertTrue(parsed.isCompanionPairing)
        assertEquals(P2pConstants.PAIRING_ROLE_COMPANION, parsed.role)
        assertEquals(1_900_000_000_000L, parsed.expiresAtMs)

        // Legacy URI without role/exp defaults safely to peer role
        val legacyUri = "zophop://p2p/pair?peerId=p1&name=Phone&pin=sha256%2Fabc&vpn=https%3A%2F%2F10.0.0.2%3A8443"
        val legacyParsed = P2pPairingPayload.parse(legacyUri)
        assertNotNull(legacyParsed)
        assertFalse(legacyParsed.isCompanionPairing)
        assertEquals(P2pConstants.PAIRING_ROLE_PEER, legacyParsed.role)
        assertEquals(0L, legacyParsed.expiresAtMs)
    }

    @Test
    fun sasCodeIsDeterministicSixDigitsAndChangesWithMaterial() {
        val code1 = CompanionSasHelper.deriveSixDigitCode("android1", "desktop1", "secA", "tok1")
        val code2 = CompanionSasHelper.deriveSixDigitCode("ANDROID1", "desktop1", "secA", "tok1")
        val code3 = CompanionSasHelper.deriveSixDigitCode("android1", "desktop2", "secA", "tok1")

        assertEquals(6, code1.length)
        assertTrue(code1.all { it.isDigit() })
        assertEquals(code1, code2)
        assertTrue(code1 != code3)
    }

    @Test
    fun companionTopicHelperAndCapabilitiesMatchDefaults() {
        assertTrue(CompanionTopicHelper.isCompanionTopic(P2pConstants.COMPANION_SYNC_REQ_TOPIC))
        assertTrue(CompanionTopicHelper.isCompanionTopic(P2pConstants.COMPANION_CALL_SIGNAL_TOPIC))
        assertFalse(CompanionTopicHelper.isCompanionTopic(P2pConstants.DIRECT_CHAT_TOPIC))
        assertTrue(CompanionCapability.WORKFLOW_SINK_READ in CompanionCapability.DEFAULT_CAPABILITIES)
        assertTrue(CompanionCapability.CALL_MEDIA in CompanionCapability.DEFAULT_CAPABILITIES)
        assertTrue(CompanionCapability.CALL_HISTORY_READ in CompanionCapability.DEFAULT_CAPABILITIES)
        assertTrue(CompanionCapability.CREDENTIALS_VIEW in CompanionCapability.DEFAULT_CAPABILITIES)
        assertTrue(CompanionCapability.SETTINGS_VIEW in CompanionCapability.DEFAULT_CAPABILITIES)
        assertEquals(5, P2pConstants.MAX_ACTIVE_COMPANION_DEVICES)
    }

    @Test
    fun companionPacketsSerializeRoundTrip() {
        val req =
            CompanionSyncRequest(
                requestId = "req-1",
                scope = CompanionSyncScope.FULL_SNAPSHOT,
                limitPerChat = P2pConstants.COMPANION_INITIAL_MESSAGES_PER_CHAT,
                includeWorkflowSinks = true,
            )
        val decodedReq = AppJson.decodeFromString<CompanionSyncRequest>(AppJson.encodeToString(req))
        assertEquals(req, decodedReq)

        val callSig =
            CompanionProxiedCallSignal(
                callId = "call-1",
                remotePeerId = "peer-remote",
                direction = "TO_REMOTE",
                callSignalJson = """{"type":"OFFER"}""",
            )
        val decodedCallSig = AppJson.decodeFromString<CompanionProxiedCallSignal>(AppJson.encodeToString(callSig))
        assertEquals(callSig, decodedCallSig)
    }

    @Test
    fun peerProfilesAndFindMyDeviceAndChunkedMediaRoundTrip() {
        val profileReq = CompanionSyncRequest(scope = CompanionSyncScope.PEER_PROFILES, epochId = "ep-1")
        val decodedProfileReq = AppJson.decodeFromString<CompanionSyncRequest>(AppJson.encodeToString(profileReq))
        assertEquals(CompanionSyncScope.PEER_PROFILES, decodedProfileReq.scope)

        val peerSummary =
            CompanionPeerSummary(
                peerId = "peer-42",
                name = "Alice",
                hasAvatar = true,
                hasCover = false,
            )
        val decodedPeer = AppJson.decodeFromString<CompanionPeerSummary>(AppJson.encodeToString(peerSummary))
        assertTrue(decodedPeer.hasAvatar)
        assertFalse(decodedPeer.hasCover)

        val findState = FindMyDeviceStatePayload(isRinging = true, sourceDeviceName = "MacBook Pro")
        val decodedFindState = AppJson.decodeFromString<FindMyDeviceStatePayload>(AppJson.encodeToString(findState))
        assertEquals(findState, decodedFindState)
        assertEquals("FIND_MY_DEVICE_RING", CompanionCommandType.FIND_MY_DEVICE_RING)
        assertEquals("FIND_MY_DEVICE_STOP", CompanionCommandType.FIND_MY_DEVICE_STOP)
        assertEquals("FIND_MY_DEVICE_STATE", CompanionEventType.FIND_MY_DEVICE_STATE)

        val chunkResp =
            CompanionMediaResponse(
                requestId = "media-req-1",
                mediaId = "m-1",
                ok = true,
                fileName = "video.mp4",
                sizeBytes = 1_200_000L,
                dataBase64 = "AAAA",
                transferMode = "CHUNKED",
                chunkIndex = 1,
                totalChunks = 3,
            )
        val decodedChunk = AppJson.decodeFromString<CompanionMediaResponse>(AppJson.encodeToString(chunkResp))
        assertEquals(1, decodedChunk.chunkIndex)
        assertEquals(3, decodedChunk.totalChunks)
        assertEquals("CHUNKED", decodedChunk.transferMode)
    }
}
