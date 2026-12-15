package dev.zophop.feature.location

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.zophop.data.AppSettings
import dev.zophop.feature.location.ui.LiveLocationPeerSettingItem
import dev.zophop.feature.location.ui.LiveLocationSettingsCard
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LiveLocationSettingsCardUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `selecting passive periodic mode reveals interval and distance chips`() {
        var updatedMode = AppSettings.LONG_TERM_IDLE_ON_DEMAND
        composeRule.setContent {
            MaterialTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    LiveLocationSettingsCard(
                        styleCredentialId = "",
                        styleUrl = "",
                        idleMode = AppSettings.LONG_TERM_IDLE_ON_DEMAND,
                        periodicMinutes = 30,
                        minDistanceMeters = 200,
                        peerItems =
                            listOf(
                                LiveLocationPeerSettingItem(
                                    peerId = "peer-1",
                                    displayName = "Alice",
                                    isAlwaysOnEnabled = true,
                                    isApproximate = false,
                                ),
                            ),
                        hasBackgroundPermissionWarning = true,
                        onSelectStyleCredentialId = {},
                        onSaveStyleUrl = {},
                        onUpdateLongTermConfig = { mode, _, _ -> updatedMode = mode },
                    )
                }
            }
        }

        composeRule.onNodeWithTag("settings_live_location_card").assertIsDisplayed()
        composeRule.onNodeWithText("Alice").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Background location permission is missing. Always-On sharing is paused.").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("live_location_idle_passive_periodic").performScrollTo().performClick()
        assertEquals(AppSettings.LONG_TERM_IDLE_PASSIVE_AND_PERIODIC, updatedMode)
    }
}
