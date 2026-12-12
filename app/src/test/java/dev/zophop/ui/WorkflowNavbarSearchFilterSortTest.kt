package dev.zophop.ui

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.testing.WorkManagerTestInitHelper
import dev.zophop.domain.model.NodeType
import dev.zophop.domain.model.Workflow
import dev.zophop.domain.model.WorkflowNode
import dev.zophop.ui.workflows.WorkflowsListScreen
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], qualifiers = "w411dp-h891dp", application = TestApp::class)
class WorkflowNavbarSearchFilterSortTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var application: Application

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        WorkManagerTestInitHelper.initializeTestWorkManager(application)
    }

    @Test
    fun workflowsListScreen_compactFilterChipsFilterAndResetList() {
        val smsActive =
            Workflow(
                id = "WF_SMS_1",
                name = "Bank OTP Alert",
                isEnabled = true,
                nodes = listOf(WorkflowNode("n1", "SMS", NodeType.SMS_TRIGGER)),
                createdAt = 1_000L,
            )
        val notifDisabled =
            Workflow(
                id = "WF_NOTIF_2",
                name = "Chat Mirror",
                isEnabled = false,
                nodes = listOf(WorkflowNode("n2", "Notif", NodeType.NOTIFICATION_TRIGGER)),
                createdAt = 2_000L,
            )

        composeTestRule.setContent {
            WorkflowsListScreen(
                workflows = listOf(notifDisabled, smsActive),
                onEditWorkflow = {},
            )
        }

        composeTestRule.onNodeWithText("Bank OTP Alert").assertIsDisplayed()
        composeTestRule.onNodeWithText("Chat Mirror").assertIsDisplayed()

        // Filter by Active status
        composeTestRule.onNodeWithText("Active").performClick()
        composeTestRule.onNodeWithText("Bank OTP Alert").assertIsDisplayed()
        composeTestRule.onNodeWithText("Chat Mirror").assertDoesNotExist()

        // Combining Active + Notif yields empty filtered state with Reset Filters button
        composeTestRule.onNodeWithText("Notif").performClick()
        composeTestRule.onNodeWithText("No matching workflows").assertIsDisplayed()
        composeTestRule.onNodeWithText("Reset Filters").performClick()

        composeTestRule.onNodeWithText("Bank OTP Alert").assertIsDisplayed()
        composeTestRule.onNodeWithText("Chat Mirror").assertIsDisplayed()
    }

    @Test
    fun mainAppScreen_navbarSearchAndSortFilterAndOrderWorkflows() {
        val viewModel = MainViewModel(application)
        val olderAlpha =
            Workflow(
                id = "WF_A1",
                name = "Alpha SMS Flow",
                isEnabled = true,
                nodes = listOf(WorkflowNode("n1", "SMS Trigger", NodeType.SMS_TRIGGER)),
                createdAt = 1_000L,
                updatedAt = 1_000L,
            )
        val newerZeta =
            Workflow(
                id = "WF_Z2",
                name = "Zeta Webhook Flow",
                isEnabled = false,
                nodes = listOf(WorkflowNode("n2", "Manual Trigger", NodeType.MANUAL_TRIGGER)),
                createdAt = 2_000L,
                updatedAt = 2_000L,
            )

        runBlocking {
            viewModel.workflowRepository.saveWorkflow(olderAlpha)
            viewModel.workflowRepository.saveWorkflow(newerZeta)
        }

        composeTestRule.setContent {
            MainAppScreen(
                viewModel = viewModel,
                hasSmsPermission = true,
                onRequestSmsPermission = {},
                hasNotificationPermission = true,
                onRequestNotificationPermission = {},
            )
        }

        composeTestRule.onNodeWithText("Workflows").performClick()

        composeTestRule.waitUntil(timeoutMillis = 3_000L) {
            runCatching {
                composeTestRule.onNodeWithText("Zeta Webhook Flow").assertExists()
                composeTestRule.onNodeWithText("Alpha SMS Flow").assertExists()
                true
            }.getOrDefault(false)
        }

        // Open Sort menu from top navbar and switch to Name (A–Z)
        composeTestRule.onNodeWithContentDescription("Sort workflows").performClick()
        composeTestRule.onNodeWithText("Name (A–Z)").performClick()
        composeTestRule.waitForIdle()

        val alphaTop = composeTestRule.onNodeWithText("Alpha SMS Flow").fetchSemanticsNode().boundsInRoot.top
        val zetaTop = composeTestRule.onNodeWithText("Zeta Webhook Flow").fetchSemanticsNode().boundsInRoot.top
        assertTrue("Expected Alpha above Zeta when sorted A-Z ($alphaTop vs $zetaTop)", alphaTop < zetaTop)
        composeTestRule.onNodeWithText("Sort: A–Z").assertIsDisplayed()

        // Open inline Search in top navbar and filter by query
        composeTestRule.onNodeWithContentDescription("Search workflows").performClick()
        composeTestRule.onNodeWithText("Search workflows, triggers, or nodes").performTextInput("Zeta")
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Zeta Webhook Flow").assertIsDisplayed()
        composeTestRule.onNodeWithText("Alpha SMS Flow").assertDoesNotExist()

        // Close search and reset controls
        composeTestRule.onNodeWithContentDescription("Close workflow search").performClick()
        composeTestRule.onNodeWithText("Reset").performClick()
        composeTestRule.waitForIdle()

        val zetaTopAfterReset = composeTestRule.onNodeWithText("Zeta Webhook Flow").fetchSemanticsNode().boundsInRoot.top
        val alphaTopAfterReset = composeTestRule.onNodeWithText("Alpha SMS Flow").fetchSemanticsNode().boundsInRoot.top
        assertTrue(
            "Expected newest-created Zeta above Alpha after reset ($zetaTopAfterReset vs $alphaTopAfterReset)",
            zetaTopAfterReset < alphaTopAfterReset,
        )

        viewModel.cancelViewModelScopeForTest()
    }
}
