package dev.zophop.ui

import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatThreadSummary
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.ui.chats.ChatSortOption
import dev.zophop.ui.chats.ChatThreadFilter
import dev.zophop.ui.chats.ConnectedChatDevice
import dev.zophop.ui.chats.filterAndSortChatThreads
import dev.zophop.ui.credentials.CredentialSortOption
import dev.zophop.ui.credentials.extractAvailableCredentialTypes
import dev.zophop.ui.credentials.filterAndSortCredentials
import dev.zophop.ui.credentials.formatCompactCredentialTypeLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CredentialAndChatControlsTest {
    private val credBearer =
        Credential(
            id = "CR000001",
            name = "Zeta API Key",
            type = CredentialType.BEARER_TOKEN,
            dataMap = mapOf("token" to "super-secret-value-never-search"),
            createdAt = 1_000L,
            updatedAt = 5_000L,
        )

    private val credNtfy =
        Credential(
            id = "CR000002",
            name = "Alpha Ntfy",
            type = CredentialType.NTFY_AUTH,
            dataMap = mapOf("password" to "hidden-pass-123"),
            createdAt = 3_000L,
            updatedAt = 3_000L,
        )

    private val credPeer =
        Credential(
            id = "CR000003",
            name = "Pixel 9 Mesh",
            type = CredentialType.P2P_PEER,
            dataMap = emptyMap(),
            createdAt = 2_000L,
            updatedAt = 4_000L,
        )

    private val allCredentials = listOf(credBearer, credNtfy, credPeer)

    @Test
    fun filterAndSortCredentials_supportsAllSortModesAndNeverSearchesSecretValues() {
        assertEquals(
            listOf("CR000002", "CR000003", "CR000001"),
            filterAndSortCredentials(allCredentials, sortOption = CredentialSortOption.NAME_ASC).map { it.id },
        )
        assertEquals(
            listOf("CR000001", "CR000003", "CR000002"),
            filterAndSortCredentials(allCredentials, sortOption = CredentialSortOption.NAME_DESC).map { it.id },
        )
        assertEquals(
            listOf("CR000002", "CR000003", "CR000001"),
            filterAndSortCredentials(allCredentials, sortOption = CredentialSortOption.CREATED_DESC).map { it.id },
        )
        assertEquals(
            listOf("CR000001", "CR000003", "CR000002"),
            filterAndSortCredentials(allCredentials, sortOption = CredentialSortOption.CREATED_ASC).map { it.id },
        )
        assertEquals(
            listOf("CR000001", "CR000003", "CR000002"),
            filterAndSortCredentials(allCredentials, sortOption = CredentialSortOption.UPDATED_DESC).map { it.id },
        )

        // In-use filter & type filter
        assertEquals(
            listOf("CR000001"),
            filterAndSortCredentials(
                allCredentials,
                linkedCredentialIds = setOf("CR000001"),
                inUseOnly = true,
            ).map { it.id },
        )
        assertEquals(
            listOf("CR000002"),
            filterAndSortCredentials(allCredentials, typeFilter = CredentialType.NTFY_AUTH).map { it.id },
        )

        // Search matches metadata (name/type/label/id)
        assertEquals(
            listOf("CR000001"),
            filterAndSortCredentials(allCredentials, searchQuery = "bearer").map { it.id },
        )
        assertEquals(
            listOf("CR000002"),
            filterAndSortCredentials(allCredentials, searchQuery = "CR000002").map { it.id },
        )
        // Security invariant: secret values inside dataMap must NOT be searchable
        assertEquals(
            emptyList<String>(),
            filterAndSortCredentials(allCredentials, searchQuery = "super-secret-value-never-search").map { it.id },
        )
        assertEquals(
            emptyList<String>(),
            filterAndSortCredentials(allCredentials, searchQuery = "hidden-pass-123").map { it.id },
        )

        assertEquals(
            listOf(CredentialType.BEARER_TOKEN, CredentialType.NTFY_AUTH, CredentialType.P2P_PEER),
            extractAvailableCredentialTypes(allCredentials),
        )
        assertEquals("Bearer", formatCompactCredentialTypeLabel(CredentialType.BEARER_TOKEN))
        assertEquals("P2P Peers", formatCompactCredentialTypeLabel(CredentialType.P2P_PEER))
    }

    @Test
    fun filterAndSortChatThreads_supportsAllFiltersAndSortModes() {
        val peerDevice =
            ConnectedChatDevice(
                peer =
                    P2pPeerConfig(
                        credentialId = "cred_alpha",
                        name = "Alpha Tablet",
                        peerId = "peer_alpha",
                        deviceName = "Alpha Tablet",
                        primaryEndpoint = "https://10.0.0.2:9443",
                        pinSha256 = "fp_alpha",
                    ),
                displayName = "Alpha Tablet",
                chatId = "p2p:peer_alpha",
                isMdnsNearby = false,
                isOnline = true,
                endpointLabel = "10.0.0.2:9443",
                lastSeenAt = 2_000L,
            )

        val peerThread =
            ChatThreadSummary(
                chatId = "p2p:peer_alpha",
                chatTitle = "Alpha Tablet",
                lastSender = "Alpha Tablet",
                lastBody = "Hey there",
                lastTopic = "chat",
                lastSourceType = "P2P",
                lastWorkflowName = "",
                lastTimestamp = 2_000L,
                messageCount = 3,
                unreadCount = 0,
                lastDirection = ChatDirection.OUTGOING,
                lastDeliveryStatus = ChatDeliveryStatus.QUEUED,
            )

        val workflowThreadUnread =
            ChatThreadSummary(
                chatId = "bank_alerts",
                chatTitle = "Zeta Bank Alerts",
                lastSender = "HDFC",
                lastBody = "OTP 123456",
                lastTopic = "bank",
                lastSourceType = "SMS",
                lastWorkflowName = "Bank Forwarder",
                lastTimestamp = 1_000L,
                messageCount = 2,
                unreadCount = 3,
                lastDirection = ChatDirection.INCOMING,
                lastDeliveryStatus = ChatDeliveryStatus.DELIVERED,
                lastExecutionId = "exec_1",
            )

        val generalWorkflowRead =
            ChatThreadSummary(
                chatId = "server_ops",
                chatTitle = "Beta Server Ops",
                lastSender = "Monitor",
                lastBody = "200 OK",
                lastTopic = "ops",
                lastSourceType = "HTTP",
                lastWorkflowName = "Health",
                lastTimestamp = 3_000L,
                messageCount = 1,
                unreadCount = 0,
                lastDirection = ChatDirection.INCOMING,
                lastDeliveryStatus = ChatDeliveryStatus.DELIVERED,
            )

        val threads = listOf(peerThread, workflowThreadUnread, generalWorkflowRead)
        val devices = listOf(peerDevice)

        assertEquals(
            listOf("server_ops", "p2p:peer_alpha", "bank_alerts"),
            filterAndSortChatThreads(threads, devices, sortOption = ChatSortOption.RECENT_DESC).map { it.chatId },
        )
        assertEquals(
            listOf("bank_alerts", "p2p:peer_alpha", "server_ops"),
            filterAndSortChatThreads(threads, devices, sortOption = ChatSortOption.OLDEST_ASC).map { it.chatId },
        )
        assertEquals(
            listOf("bank_alerts", "server_ops", "p2p:peer_alpha"),
            filterAndSortChatThreads(threads, devices, sortOption = ChatSortOption.UNREAD_FIRST).map { it.chatId },
        )
        assertEquals(
            listOf("p2p:peer_alpha", "server_ops", "bank_alerts"),
            filterAndSortChatThreads(threads, devices, sortOption = ChatSortOption.NAME_ASC).map { it.chatId },
        )
        assertEquals(
            listOf("bank_alerts", "server_ops", "p2p:peer_alpha"),
            filterAndSortChatThreads(threads, devices, sortOption = ChatSortOption.NAME_DESC).map { it.chatId },
        )

        assertEquals(
            listOf("bank_alerts"),
            filterAndSortChatThreads(threads, devices, threadFilter = ChatThreadFilter.UNREAD).map { it.chatId },
        )
        assertEquals(
            listOf("p2p:peer_alpha"),
            filterAndSortChatThreads(threads, devices, threadFilter = ChatThreadFilter.PEERS).map { it.chatId },
        )
        assertEquals(
            listOf("server_ops", "bank_alerts"),
            filterAndSortChatThreads(threads, devices, threadFilter = ChatThreadFilter.WORKFLOWS).map { it.chatId },
        )
        assertEquals(
            listOf("p2p:peer_alpha"),
            filterAndSortChatThreads(threads, devices, threadFilter = ChatThreadFilter.QUEUED).map { it.chatId },
        )
    }

    @Test
    fun matchesSettingsQuery_supportsMultiTokenMatching() {
        assertTrue(matchesSettingsQuery("", "Vault Security & Lock", "biometrics pin"))
        assertTrue(matchesSettingsQuery("biometrics", "Vault Security & Lock", "biometrics pin"))
        assertTrue(matchesSettingsQuery("vault pin", "Vault Security & Lock", "biometrics pin"))
        assertFalse(matchesSettingsQuery("battery vault", "Vault Security & Lock", "biometrics pin"))
    }
}
