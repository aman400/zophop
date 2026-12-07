package dev.zophop.ui.preconditions

import dev.zophop.data.PreconditionEntity
import dev.zophop.domain.model.AppJson
import dev.zophop.domain.model.PreconditionType
import dev.zophop.domain.model.WorkflowGraph
import dev.zophop.domain.model.WorkflowNode
import org.junit.Assert.assertEquals
import org.junit.Test

class PreconditionListControlsTest {
    private val vpnActive =
        PreconditionEntity(
            id = "PR000001",
            name = "WireGuard Tunnel",
            type = PreconditionType.VPN_CHECK.name,
            isEnabled = true,
            updatedAt = 5_000L,
        )

    private val healthPaused =
        PreconditionEntity(
            id = "PR000002",
            name = "Alpha Server Ping",
            type = PreconditionType.HEALTH_CHECK.name,
            isEnabled = false,
            targetUrl = "https://health.internal.local/status",
            updatedAt = 2_000L,
        )

    private val gpsActive =
        PreconditionEntity(
            id = "PR000003",
            name = "Zeta Geofence",
            type = PreconditionType.GPS_CHECK.name,
            isEnabled = true,
            updatedAt = 3_000L,
        )

    private val chainedPaused =
        PreconditionEntity(
            id = "PR000004",
            name = "Home Arrival Chain",
            type = PreconditionType.CHAINED_CHECK.name,
            isEnabled = false,
            requiredCarrier = "T-Mobile",
            pipelineJson =
                AppJson.encodeToString(
                    WorkflowGraph(
                        nodes =
                            listOf(
                                WorkflowNode("n1", "Internet", PreconditionType.INTERNET_CHECK.name),
                                WorkflowNode("n2", "Battery", PreconditionType.BATTERY_CHECK.name),
                            ),
                    ),
                ),
            updatedAt = 1_000L,
        )

    private val allPreconditions = listOf(vpnActive, healthPaused, gpsActive, chainedPaused)

    @Test
    fun filterAndSortPreconditions_supportsAllSortModes() {
        assertEquals(
            listOf("PR000001", "PR000003", "PR000002", "PR000004"),
            filterAndSortPreconditions(allPreconditions, sortOption = PreconditionSortOption.UPDATED_DESC)
                .map { it.id },
        )
        assertEquals(
            listOf("PR000004", "PR000002", "PR000003", "PR000001"),
            filterAndSortPreconditions(allPreconditions, sortOption = PreconditionSortOption.UPDATED_ASC)
                .map { it.id },
        )
        assertEquals(
            listOf("PR000002", "PR000004", "PR000001", "PR000003"),
            filterAndSortPreconditions(allPreconditions, sortOption = PreconditionSortOption.NAME_ASC)
                .map { it.id },
        )
        assertEquals(
            listOf("PR000003", "PR000001", "PR000004", "PR000002"),
            filterAndSortPreconditions(allPreconditions, sortOption = PreconditionSortOption.NAME_DESC)
                .map { it.id },
        )
        assertEquals(
            listOf("PR000001", "PR000003", "PR000002", "PR000004"),
            filterAndSortPreconditions(allPreconditions, sortOption = PreconditionSortOption.ACTIVE_FIRST)
                .map { it.id },
        )
    }

    @Test
    fun filterAndSortPreconditions_filtersByCategoryAndSearchQuery() {
        assertEquals(
            listOf("PR000001", "PR000003"),
            filterAndSortPreconditions(
                allPreconditions,
                categoryFilter = PreconditionCategoryFilter.ACTIVE,
            ).map { it.id },
        )
        assertEquals(
            listOf("PR000002", "PR000004"),
            filterAndSortPreconditions(
                allPreconditions,
                categoryFilter = PreconditionCategoryFilter.PAUSED,
            ).map { it.id },
        )
        assertEquals(
            listOf("PR000001", "PR000004"),
            filterAndSortPreconditions(
                allPreconditions,
                categoryFilter = PreconditionCategoryFilter.NETWORK_VPN,
            ).map { it.id },
        )
        assertEquals(
            listOf("PR000002"),
            filterAndSortPreconditions(
                allPreconditions,
                categoryFilter = PreconditionCategoryFilter.HEALTHCHECK,
            ).map { it.id },
        )
        assertEquals(
            listOf("PR000003", "PR000004"),
            filterAndSortPreconditions(
                allPreconditions,
                categoryFilter = PreconditionCategoryFilter.HARDWARE_GPS,
            ).map { it.id },
        )
        assertEquals(
            listOf("PR000004"),
            filterAndSortPreconditions(
                allPreconditions,
                categoryFilter = PreconditionCategoryFilter.CHAINED,
            ).map { it.id },
        )

        // Search by target URL, carrier, ID, and type
        assertEquals(
            listOf("PR000002"),
            filterAndSortPreconditions(allPreconditions, searchQuery = "health.internal.local").map { it.id },
        )
        assertEquals(
            listOf("PR000004"),
            filterAndSortPreconditions(allPreconditions, searchQuery = "t-mobile").map { it.id },
        )
        assertEquals(
            listOf("PR000003"),
            filterAndSortPreconditions(allPreconditions, searchQuery = "PR000003").map { it.id },
        )
    }
}
