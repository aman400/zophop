package dev.zophop.ui

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.testing.WorkManagerTestInitHelper
import dev.zophop.data.AppDatabase
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.CredentialEntity
import dev.zophop.data.PreconditionEntity
import dev.zophop.data.getInstance
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.domain.model.PreconditionType
import dev.zophop.ui.workflows.NodeSearchField
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], qualifiers = "w411dp-h891dp", application = TestApp::class)
class AllTabsSearchFilterSortUiTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var application: Application

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        WorkManagerTestInitHelper.initializeTestWorkManager(application)
    }

    @Test
    fun mainAppScreen_preconditionsTab_supportsNavbarSearchFilterAndSort() {
        val db = AppDatabase.getInstance(application)
        runBlocking {
            db.preconditionDao().getAllPreconditions().forEach {
                db.preconditionDao().deletePreconditionById(it.id)
            }
            db.preconditionDao().insertOrUpdatePrecondition(
                PreconditionEntity(
                    id = "PR_ZETA",
                    name = "Zeta VPN Check",
                    type = PreconditionType.VPN_CHECK.name,
                    isEnabled = true,
                    updatedAt = 2_000L,
                ),
            )
            db.preconditionDao().insertOrUpdatePrecondition(
                PreconditionEntity(
                    id = "PR_ALPHA",
                    name = "Alpha Battery Gate",
                    type = PreconditionType.BATTERY_CHECK.name,
                    isEnabled = false,
                    updatedAt = 1_000L,
                ),
            )
        }

        val viewModel = MainViewModel(application)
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
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Preconditions (2)").performClick()
        composeTestRule.waitUntil(timeoutMillis = 3_000L) {
            runCatching {
                composeTestRule.onNodeWithText("Zeta VPN Check").assertExists()
                composeTestRule.onNodeWithText("Alpha Battery Gate").assertExists()
                true
            }.getOrDefault(false)
        }

        // Default is UPDATED_DESC: Zeta (2000) above Alpha (1000)
        val zetaInitialTop = composeTestRule.onNodeWithText("Zeta VPN Check").fetchSemanticsNode().boundsInRoot.top
        val alphaInitialTop = composeTestRule.onNodeWithText("Alpha Battery Gate").fetchSemanticsNode().boundsInRoot.top
        assertTrue(zetaInitialTop < alphaInitialTop)

        // Sort by Name (A–Z) via navbar
        composeTestRule.onNodeWithContentDescription("Sort preconditions").performClick()
        composeTestRule.onNodeWithText("Name (A–Z)").performClick()
        composeTestRule.waitForIdle()

        val alphaSortedTop = composeTestRule.onNodeWithText("Alpha Battery Gate").fetchSemanticsNode().boundsInRoot.top
        val zetaSortedTop = composeTestRule.onNodeWithText("Zeta VPN Check").fetchSemanticsNode().boundsInRoot.top
        assertTrue(alphaSortedTop < zetaSortedTop)
        composeTestRule.onNodeWithText("Sort: A–Z").assertIsDisplayed()

        // Search via navbar
        composeTestRule.onNodeWithContentDescription("Search preconditions").performClick()
        composeTestRule.onNodeWithText("Search preconditions or checks").performTextInput("Zeta")
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Zeta VPN Check").assertIsDisplayed()
        composeTestRule.onNodeWithText("Alpha Battery Gate").assertDoesNotExist()

        // Combining search "Zeta" with Paused pill shows empty state + Reset Filters
        composeTestRule.onNodeWithText("Paused").performClick()
        composeTestRule.onNodeWithText("No matching preconditions").assertIsDisplayed()
        composeTestRule.onNodeWithText("Reset Filters").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Zeta VPN Check").assertIsDisplayed()
        composeTestRule.onNodeWithText("Alpha Battery Gate").assertIsDisplayed()

        viewModel.cancelViewModelScopeForTest()
    }

    @Test
    fun mainAppScreen_vaultTab_supportsNavbarSearchFilterAndSortWithoutLeakingSecrets() {
        val db = AppDatabase.getInstance(application)
        runBlocking {
            db.credentialDao().insertOrUpdateCredential(
                CredentialEntity.fromDomain(
                    Credential(
                        id = "CR_ALPHA",
                        name = "Alpha Bearer Key",
                        type = CredentialType.BEARER_TOKEN,
                        dataMap = mapOf("token" to "top-secret-bearer-token"),
                        createdAt = 1_000L,
                        updatedAt = 1_000L,
                    ),
                ),
            )
            db.credentialDao().insertOrUpdateCredential(
                CredentialEntity.fromDomain(
                    Credential(
                        id = "CR_ZETA",
                        name = "Zeta Ntfy Auth",
                        type = CredentialType.NTFY_AUTH,
                        dataMap = mapOf("password" to "top-secret-ntfy-pass"),
                        createdAt = 3_000L,
                        updatedAt = 3_000L,
                    ),
                ),
            )
        }

        val viewModel = MainViewModel(application)
        composeTestRule.setContent {
            MainAppScreen(
                viewModel = viewModel,
                hasSmsPermission = true,
                onRequestSmsPermission = {},
                hasNotificationPermission = true,
                onRequestNotificationPermission = {},
            )
        }

        composeTestRule.onNodeWithText("Vault").performClick()
        composeTestRule.waitUntil(timeoutMillis = 3_000L) {
            runCatching {
                composeTestRule.onNodeWithText("Alpha Bearer Key").assertExists()
                composeTestRule.onNodeWithText("Zeta Ntfy Auth").assertExists()
                true
            }.getOrDefault(false)
        }

        // Default is NAME_ASC: Alpha above Zeta
        val alphaInitialTop = composeTestRule.onNodeWithText("Alpha Bearer Key").fetchSemanticsNode().boundsInRoot.top
        val zetaInitialTop = composeTestRule.onNodeWithText("Zeta Ntfy Auth").fetchSemanticsNode().boundsInRoot.top
        assertTrue(alphaInitialTop < zetaInitialTop)

        // Sort by Newest created via navbar -> Zeta (3000) above Alpha (1000)
        composeTestRule.onNodeWithContentDescription("Sort credentials").performClick()
        composeTestRule.onNodeWithText("Newest created").performClick()
        composeTestRule.waitForIdle()

        val zetaSortedTop = composeTestRule.onNodeWithText("Zeta Ntfy Auth").fetchSemanticsNode().boundsInRoot.top
        val alphaSortedTop = composeTestRule.onNodeWithText("Alpha Bearer Key").fetchSemanticsNode().boundsInRoot.top
        assertTrue(zetaSortedTop < alphaSortedTop)
        composeTestRule.onNodeWithText("Sort: Newest").assertIsDisplayed()

        // Search must NOT match secret values in dataMap
        composeTestRule.onNodeWithContentDescription("Search credentials").performClick()
        composeTestRule.onNodeWithText("Search credentials or types").performTextInput("top-secret-bearer-token")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("No matching credentials").assertIsDisplayed()

        // Reset restores all items
        composeTestRule.onNodeWithText("Reset Filters").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Alpha Bearer Key").assertIsDisplayed()
        composeTestRule.onNodeWithText("Zeta Ntfy Auth").assertIsDisplayed()

        viewModel.cancelViewModelScopeForTest()
    }

    @Test
    fun mainAppScreen_chatsTab_supportsFilterPillsAndNavbarSort() {
        val db = AppDatabase.getInstance(application)
        runBlocking {
            db.chatDao().clearAllChats()
            db.credentialDao().insertOrUpdateCredential(
                CredentialEntity.fromDomain(
                    Credential(
                        id = "cred_peer_beta",
                        name = "Beta Pixel",
                        type = CredentialType.P2P_PEER,
                        dataMap =
                            mapOf(
                                "peerId" to "peer_beta",
                                "deviceName" to "Beta Pixel",
                                "primaryEndpoint" to "https://192.168.1.50:9443",
                            ),
                        createdAt = 1_000L,
                        updatedAt = 1_000L,
                    ),
                ),
            )
            val now = System.currentTimeMillis()
            db.chatDao().insertMessage(
                ChatMessageEntity(
                    id = "msg_peer_queued",
                    chatId = "p2p:peer_beta",
                    chatTitle = "Beta Pixel",
                    sender = "Me",
                    body = "Queued direct ping",
                    sourceType = "P2P",
                    direction = ChatDirection.OUTGOING,
                    targetPeerId = "peer_beta",
                    deliveryStatus = ChatDeliveryStatus.QUEUED,
                    timestamp = now,
                    nextRetryAtMs = now + 600_000L,
                    queueDeadlineMs = now + 600_000L,
                    isRead = true,
                ),
            )
            db.chatDao().insertMessage(
                ChatMessageEntity(
                    id = "msg_wf_unread",
                    chatId = "alpha_bank",
                    chatTitle = "Alpha Bank",
                    sender = "Bank",
                    body = "Alert message",
                    sourceType = "SMS",
                    workflowName = "Bank Forwarder",
                    executionId = "exec_99",
                    direction = ChatDirection.INCOMING,
                    deliveryStatus = ChatDeliveryStatus.DELIVERED,
                    timestamp = now - 60_000L,
                    isRead = false,
                ),
            )
        }

        val viewModel = MainViewModel(application)
        composeTestRule.setContent {
            MainAppScreen(
                viewModel = viewModel,
                hasSmsPermission = true,
                onRequestSmsPermission = {},
                hasNotificationPermission = true,
                onRequestNotificationPermission = {},
            )
        }

        composeTestRule.waitForIdle()
        composeTestRule.waitUntil(timeoutMillis = 3_000L) {
            runCatching {
                composeTestRule.onNodeWithText("Beta Pixel").assertExists()
                composeTestRule.onNodeWithText("Alpha Bank").assertExists()
                true
            }.getOrDefault(false)
        }

        // Default is RECENT_DESC: Beta above Alpha
        val betaTop = composeTestRule.onNodeWithText("Beta Pixel").fetchSemanticsNode().boundsInRoot.top
        val alphaTop = composeTestRule.onNodeWithText("Alpha Bank").fetchSemanticsNode().boundsInRoot.top
        assertTrue(betaTop < alphaTop)

        // Sort by Unread first via navbar -> Alpha (unread) moves above Beta
        composeTestRule.onNodeWithContentDescription("Sort chats").performClick()
        composeTestRule.onNodeWithText("Unread first").performClick()
        composeTestRule.waitForIdle()

        val alphaUnreadTop = composeTestRule.onNodeWithText("Alpha Bank").fetchSemanticsNode().boundsInRoot.top
        val betaUnreadTop = composeTestRule.onNodeWithText("Beta Pixel").fetchSemanticsNode().boundsInRoot.top
        assertTrue(alphaUnreadTop < betaUnreadTop)
        composeTestRule.onNodeWithText("Sort: Unread").assertIsDisplayed()

        // Filter by Queued pill shows only Beta Pixel
        composeTestRule.onNodeWithText("Queued").performClick()
        composeTestRule.onNodeWithText("Beta Pixel").assertIsDisplayed()
        composeTestRule.onNodeWithText("Alpha Bank").assertDoesNotExist()

        // Reset returns both
        composeTestRule.onNodeWithText("Reset").performClick()
        composeTestRule.onNodeWithText("Beta Pixel").assertIsDisplayed()
        composeTestRule.onNodeWithText("Alpha Bank").assertIsDisplayed()

        viewModel.cancelViewModelScopeForTest()
    }

    @Test
    fun mainAppScreen_settingsTab_supportsNavbarSearchAndEmptyState() {
        val viewModel = MainViewModel(application)
        composeTestRule.setContent {
            MainAppScreen(
                viewModel = viewModel,
                hasSmsPermission = true,
                onRequestSmsPermission = {},
                hasNotificationPermission = true,
                onRequestNotificationPermission = {},
            )
        }

        composeTestRule.onNodeWithText("Settings").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Automation & Engine").assertIsDisplayed()

        // Search for "biometrics" filters down to Vault Security & Lock
        composeTestRule.onNodeWithContentDescription("Search settings").performClick()
        composeTestRule.onNodeWithText("Search settings or permissions").performTextInput("biometrics")
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Vault Security & Lock").assertIsDisplayed()
        composeTestRule.onNodeWithText("Automation & Engine").assertDoesNotExist()

        // Query matching nothing renders empty card with Clear Search button
        composeTestRule.onNodeWithContentDescription("Clear search").performClick()
        composeTestRule.onNodeWithText("Search settings or permissions").performTextInput("zzzznonexistent")
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("No matching settings").assertIsDisplayed()
        composeTestRule.onNodeWithText("Clear Search").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Automation & Engine").assertIsDisplayed()

        viewModel.cancelViewModelScopeForTest()
    }

    @Test
    fun mainAppScreen_navbarSearch_staysSingleLineForLongPlaceholderAndLongInput() {
        val viewModel = MainViewModel(application)
        composeTestRule.setContent {
            Box(modifier = Modifier.width(320.dp)) {
                MainAppScreen(
                    viewModel = viewModel,
                    hasSmsPermission = true,
                    onRequestSmsPermission = {},
                    hasNotificationPermission = true,
                    onRequestNotificationPermission = {},
                )
            }
        }

        composeTestRule.onAllNodesWithText("Workflows")[0].performClick()
        composeTestRule.onNodeWithContentDescription("Search workflows").performClick()
        composeTestRule.waitForIdle()

        val searchNode = composeTestRule.onNodeWithText("Search workflows, triggers, or nodes")
        searchNode.assertIsDisplayed()
        val semanticsNode = searchNode.fetchSemanticsNode()
        val initialHeight = semanticsNode.boundsInRoot.height

        searchNode.performTextInput("very long query that overflows horizontally\nand has newline")
        composeTestRule.waitForIdle()

        val afterInputNode =
            composeTestRule
                .onNodeWithText("very long query that overflows horizontally and has newline")
                .fetchSemanticsNode()
        val afterHeight = afterInputNode.boundsInRoot.height
        val afterTextLayouts = mutableListOf<TextLayoutResult>()
        afterInputNode.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(afterTextLayouts)
        val inputLineCount = afterTextLayouts.firstOrNull()?.lineCount ?: -1
        val editableText = afterInputNode.config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()
        assertTrue("Newlines should be collapsed in search input", !editableText.contains('\n'))
        assertTrue("Expected input to stay 1 line (lineCount=$inputLineCount, height=$afterHeight)", inputLineCount <= 1)
        assertTrue(
            "Expected search input height to remain single-line (was $initialHeight, now $afterHeight)",
            afterHeight <= initialHeight + 1f,
        )

        viewModel.cancelViewModelScopeForTest()
    }

    @Test
    fun navbarSearch_longPlaceholder_matchesShortPlaceholderSingleLineHeight() {
        composeTestRule.setContent {
            Column(modifier = Modifier.width(320.dp)) {
                NavbarSearchTopAppBar(
                    query = "",
                    placeholder = "Search",
                    closeContentDescription = "Close short search",
                    onClose = {},
                    onQueryChange = {},
                )
                NavbarSearchTopAppBar(
                    query = "",
                    placeholder = "Search workflows, triggers, or nodes with a very long placeholder",
                    closeContentDescription = "Close long search",
                    onClose = {},
                    onQueryChange = {},
                )
                var nodeQuery by remember { mutableStateOf("") }
                NodeSearchField(
                    query = nodeQuery,
                    onQueryChange = { nodeQuery = it },
                    placeholder = "Short",
                )
                var longNodeQuery by remember { mutableStateOf("") }
                NodeSearchField(
                    query = longNodeQuery,
                    onQueryChange = { longNodeQuery = it },
                    placeholder = "Search nodes by name, category, or detailed description...",
                )
            }
        }
        composeTestRule.waitForIdle()

        val shortNavbarHeight = composeTestRule.onNodeWithText("Search").fetchSemanticsNode().boundsInRoot.height
        val longNavbarHeight =
            composeTestRule
                .onNodeWithText("Search workflows, triggers, or nodes with a very long placeholder")
                .fetchSemanticsNode()
                .boundsInRoot
                .height
        assertTrue(
            "Expected long navbar placeholder height ($longNavbarHeight) to equal short 1-line height ($shortNavbarHeight)",
            abs(longNavbarHeight - shortNavbarHeight) <= 1f,
        )

        val shortNodeHeight = composeTestRule.onNodeWithText("Short").fetchSemanticsNode().boundsInRoot.height
        val longNodeSearchNode =
            composeTestRule.onNodeWithText("Search nodes by name, category, or detailed description...")
        val longNodeHeight = longNodeSearchNode.fetchSemanticsNode().boundsInRoot.height
        assertTrue(
            "Expected long node search placeholder height ($longNodeHeight) to equal short 1-line height ($shortNodeHeight)",
            abs(longNodeHeight - shortNodeHeight) <= 1f,
        )

        longNodeSearchNode.performTextInput("overflowing horizontally\nand newline")
        composeTestRule.waitForIdle()
        val afterNodeSearch =
            composeTestRule.onNodeWithText("overflowing horizontally and newline").fetchSemanticsNode()
        assertTrue(
            "Expected node search height (${afterNodeSearch.boundsInRoot.height}) to match single-line height ($shortNodeHeight)",
            abs(afterNodeSearch.boundsInRoot.height - shortNodeHeight) <= 1f,
        )
    }
}
