package dev.zophop.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.zophop.ui.preconditions.AddChainNodeDialog
import dev.zophop.ui.workflows.AddNodeScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], application = TestApp::class)
class NodeSearchUiTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun addNodeScreen_filtersByNameAndDescriptionAndClearsEmptyState() {
        var selectedType: String? = null
        composeTestRule.setContent {
            AddNodeScreen(
                workflowTriggerType = null,
                onBack = {},
                onSelectNodeType = { selectedType = it },
            )
        }

        // Initial list includes nodes across categories
        composeTestRule.onNodeWithText("JSON Parser").assertExists()
        composeTestRule.onNodeWithText("Send System Notification").assertExists()

        // Search by node name
        composeTestRule.onNodeWithTag("add_node_search_field").performTextInput("JSON")
        composeTestRule.onNodeWithText("JSON Parser").assertIsDisplayed()
        assertEquals(0, composeTestRule.onAllNodesWithText("Send System Notification").fetchSemanticsNodes().size)

        // Clear search using trailing clear icon and search by description
        composeTestRule.onNodeWithContentDescription("Clear search").performClick()
        composeTestRule.onNodeWithText("Send System Notification").assertExists()

        composeTestRule.onNodeWithTag("add_node_search_field").performTextInput("target server")
        composeTestRule.onNodeWithText("HTTP Webhook Action").assertIsDisplayed()
        assertEquals(0, composeTestRule.onAllNodesWithText("JSON Parser").fetchSemanticsNodes().size)

        // Unmatched search shows empty state with Clear search button
        composeTestRule.onNodeWithContentDescription("Clear search").performClick()
        composeTestRule.onNodeWithTag("add_node_search_field").performTextInput("nonexistent_xyz_node")
        composeTestRule.onNodeWithText("No matching nodes").assertIsDisplayed()
        composeTestRule.onNodeWithText("Clear search").performClick()
        composeTestRule.onNodeWithText("HTTP Webhook Action").assertExists()

        // Selecting a filtered node invokes callback
        composeTestRule.onNodeWithTag("add_node_search_field").performTextInput("HTTP Webhook")
        composeTestRule.onNodeWithText("HTTP Webhook Action").performClick()
        assertEquals("HTTP_ACTION", selectedType)
    }

    @Test
    fun addChainNodeDialog_initialPrecondition_filtersByNameAndDescription() {
        var selectedType: String? = null
        composeTestRule.setContent {
            AddChainNodeDialog(
                title = "Select Initial Precondition Check",
                isInitialPrecondition = true,
                onDismiss = {},
                onSelectType = { selectedType = it },
            )
        }

        composeTestRule.onNodeWithText("VPN Condition Check").assertExists()
        composeTestRule.onNodeWithText("HTTP Webhook Action").assertExists()

        // Search by description of HTTP Webhook Action
        composeTestRule.onNodeWithTag("add_chain_node_search_field").performTextInput("target server")
        composeTestRule.onNodeWithText("HTTP Webhook Action").assertExists()
        assertEquals(0, composeTestRule.onAllNodesWithText("VPN Condition Check").fetchSemanticsNodes().size)

        // Unmatched query displays empty state and restores after clearing
        composeTestRule.onNodeWithContentDescription("Clear search").performClick()
        composeTestRule.onNodeWithTag("add_chain_node_search_field").performTextInput("zzz_missing")
        composeTestRule.onNodeWithText("No matching nodes").assertExists()
        composeTestRule.onNodeWithText("Clear search").performClick()
        composeTestRule.onNodeWithText("VPN Condition Check").assertExists()

        // Search by description ("Tailscale") and select VPN Condition Check
        composeTestRule.onNodeWithTag("add_chain_node_search_field").performTextInput("Tailscale")
        composeTestRule.onNodeWithText("VPN Condition Check").performClick()
        assertEquals("VPN_CHECK", selectedType)
    }

    @Test
    fun addChainNodeDialog_pipelineStep_filtersAcrossCategoriesByNameAndDescription() {
        var selectedType: String? = null
        composeTestRule.setContent {
            AddChainNodeDialog(
                title = "Select Pipeline Step Node",
                isInitialPrecondition = false,
                onDismiss = {},
                onSelectType = { selectedType = it },
            )
        }

        // Search by description across Logic/Extraction categories
        composeTestRule.onNodeWithTag("add_chain_node_search_field").performTextInput("conditional logic")
        composeTestRule.onNodeWithText("Condition Evaluator").assertExists()
        assertEquals(0, composeTestRule.onAllNodesWithText("Template Formatter").fetchSemanticsNodes().size)

        composeTestRule.onNodeWithText("Condition Evaluator").performClick()
        assertEquals("CONDITION", selectedType)
    }
}
