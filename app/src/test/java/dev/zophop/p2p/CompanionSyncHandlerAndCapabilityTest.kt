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

    @Test
    fun chunkFullSnapshotBatchSplitsOversizedSnapshotAndPreservesOrder() {
        val peer =
            dev.zophop.plugin.p2p.CompanionPeerSummary(
                peerId = "peer-1",
                name = "Alice",
            )
        val largeBody = "x".repeat(1_200)
        val messages =
            (1..20).map { i ->
                dev.zophop.plugin.p2p.CompanionMessageSnapshot(
                    id = "m-$i",
                    chatId = "p2p:peer-1",
                    chatTitle = "Alice",
                    sender = "Alice",
                    body = largeBody,
                    timestamp = i.toLong(),
                )
            }
        val reactions =
            (1..10).map { i ->
                dev.zophop.plugin.p2p.CompanionReactionSnapshot(
                    messageId = "m-$i",
                    chatId = "p2p:peer-1",
                    reactorPeerId = "peer-1",
                    reactorName = "Alice",
                    emoji = "👍",
                    updatedAt = i.toLong(),
                )
            }
        val batch =
            dev.zophop.plugin.p2p.CompanionSyncBatch(
                requestId = "req-1",
                scope = dev.zophop.plugin.p2p.CompanionSyncScope.FULL_SNAPSHOT,
                epochId = "ep-1",
                status = "OK",
                latestSeq = 42L,
                peers = listOf(peer),
                messages = messages,
                reactions = reactions,
            )

        val chunks = CompanionSyncHandler.chunkFullSnapshotBatch(batch, maxBatchJsonBytes = 6_000)
        assertTrue("Expected multiple chunks, got ${chunks.size}", chunks.size > 1)
        assertEquals(listOf(peer), chunks.first().peers)
        chunks.drop(1).forEach { chunk ->
            assertTrue(chunk.peers.isEmpty())
            assertEquals(null, chunk.config)
            assertEquals(null, chunk.localProfile)
        }
        chunks.dropLast(1).forEachIndexed { idx, chunk ->
            assertTrue(chunk.hasMore)
            assertEquals(0L, chunk.latestSeq)
            assertEquals("chunk:${idx + 1}/${chunks.size}", chunk.nextPageToken)
        }
        assertFalse(chunks.last().hasMore)
        assertEquals(42L, chunks.last().latestSeq)
        assertEquals("chunk:${chunks.size}/${chunks.size}", chunks.last().nextPageToken)
        assertEquals(messages, chunks.flatMap { it.messages })
        assertEquals(reactions, chunks.flatMap { it.reactions })
        chunks.forEach { chunk ->
            val size = dev.zophop.domain.model.AppJson.encodeToString(chunk).toByteArray(Charsets.UTF_8).size
            assertTrue("Chunk exceeded max size: $size", size <= 6_000)
        }
    }

    @Test
    fun chunkFullSnapshotBatchLeavesSmallSnapshotUnchanged() {
        val batch =
            dev.zophop.plugin.p2p.CompanionSyncBatch(
                requestId = "req-small",
                scope = dev.zophop.plugin.p2p.CompanionSyncScope.FULL_SNAPSHOT,
                epochId = "ep-1",
                latestSeq = 7L,
                messages =
                    listOf(
                        dev.zophop.plugin.p2p.CompanionMessageSnapshot(
                            id = "m-1",
                            chatId = "p2p:peer-1",
                            chatTitle = "Alice",
                            sender = "Alice",
                            body = "hi",
                            timestamp = 1L,
                        ),
                    ),
            )
        val chunks = CompanionSyncHandler.chunkFullSnapshotBatch(batch, maxBatchJsonBytes = 400_000)
        assertEquals(listOf(batch), chunks)
    }

    @Test
    fun chunkFullSnapshotBatchKeepsSingleOversizedMessageInOwnChunk() {
        val oversized =
            dev.zophop.plugin.p2p.CompanionMessageSnapshot(
                id = "m-big",
                chatId = "p2p:peer-1",
                chatTitle = "Alice",
                sender = "Alice",
                body = "z".repeat(2_000),
                timestamp = 1L,
            )
        val small =
            dev.zophop.plugin.p2p.CompanionMessageSnapshot(
                id = "m-small",
                chatId = "p2p:peer-1",
                chatTitle = "Alice",
                sender = "Alice",
                body = "ok",
                timestamp = 2L,
            )
        val peer =
            dev.zophop.plugin.p2p.CompanionPeerSummary(
                peerId = "peer-1",
                name = "Alice",
            )
        val batch =
            dev.zophop.plugin.p2p.CompanionSyncBatch(
                requestId = "req-oversized",
                scope = dev.zophop.plugin.p2p.CompanionSyncScope.FULL_SNAPSHOT,
                epochId = "ep-1",
                latestSeq = 12L,
                peers = listOf(peer),
                messages = listOf(oversized, small),
            )

        val chunks = CompanionSyncHandler.chunkFullSnapshotBatch(batch, maxBatchJsonBytes = 1_000)
        assertEquals(listOf(peer), chunks.first().peers)
        assertTrue(chunks.first().messages.isEmpty())
        assertEquals(listOf(oversized), chunks[1].messages)
        assertEquals(listOf(small), chunks[2].messages)
        assertTrue(chunks[0].hasMore)
        assertTrue(chunks[1].hasMore)
        assertFalse(chunks[2].hasMore)
        assertEquals(0L, chunks[0].latestSeq)
        assertEquals(0L, chunks[1].latestSeq)
        assertEquals(12L, chunks[2].latestSeq)
        assertEquals("chunk:1/3", chunks[0].nextPageToken)
        assertEquals("chunk:2/3", chunks[1].nextPageToken)
        assertEquals("chunk:3/3", chunks[2].nextPageToken)
    }
}
