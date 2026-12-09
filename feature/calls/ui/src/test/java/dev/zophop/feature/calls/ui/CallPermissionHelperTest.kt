package dev.zophop.feature.calls.ui

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CallPermissionHelperTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun microphoneRationaleDialog_recoverable_triggersRetryAndSettings() {
        var retried = false
        var openedSettings = false
        composeRule.setContent {
            MaterialTheme {
                CallPermissionRationaleDialog(
                    state =
                        CallPermissionRationaleState(
                            kind = CallPermissionKind.MICROPHONE,
                            isPermanentlyDenied = false,
                        ),
                    onDismiss = {},
                    onOpenSettings = { openedSettings = true },
                    onRetryPermission = { retried = true },
                )
            }
        }

        composeRule.onNodeWithTag("call_permission_rationale_dialog").assertIsDisplayed()
        composeRule.onNodeWithText("Microphone Permission Required").assertIsDisplayed()
        composeRule.onNodeWithText("Try Again").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Open Settings").assertIsDisplayed().performClick()
        assertTrue(retried)
        assertTrue(openedSettings)
    }

    @Test
    fun microphoneRationaleDialog_permanentlyDenied_hidesRetryAndOpensSettings() {
        var openedSettings = false
        composeRule.setContent {
            MaterialTheme {
                CallPermissionRationaleDialog(
                    state =
                        CallPermissionRationaleState(
                            kind = CallPermissionKind.MICROPHONE,
                            isPermanentlyDenied = true,
                        ),
                    onDismiss = {},
                    onOpenSettings = { openedSettings = true },
                    onRetryPermission = {},
                )
            }
        }

        composeRule.onNodeWithTag("call_permission_rationale_dialog").assertIsDisplayed()
        composeRule.onNodeWithText("Try Again").assertDoesNotExist()
        composeRule.onNodeWithText("Open Settings").assertIsDisplayed().performClick()
        assertTrue(openedSettings)
    }

    @Test
    fun bluetoothRationaleDialog_showsNearbyDevicesCopy() {
        var dismissed = false
        composeRule.setContent {
            MaterialTheme {
                CallPermissionRationaleDialog(
                    state =
                        CallPermissionRationaleState(
                            kind = CallPermissionKind.BLUETOOTH,
                            isPermanentlyDenied = false,
                        ),
                    onDismiss = { dismissed = true },
                    onOpenSettings = {},
                    onRetryPermission = {},
                )
            }
        }

        composeRule.onNodeWithText("Nearby Devices Permission Required").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
        assertTrue(dismissed)
    }

    @Test
    fun requestedFlagLifecycle_marksAndClearsRationaleTracking() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("call_perm_test_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        assertFalse(shouldShowCallPermissionRationaleBeforeRequest(null, prefs, CallPermissionKind.MICROPHONE))

        markCallPermissionRequested(prefs, CallPermissionKind.MICROPHONE)
        assertTrue(shouldShowCallPermissionRationaleBeforeRequest(null, prefs, CallPermissionKind.MICROPHONE))
        assertTrue(
            resolveCallPermissionRejectionState(null, prefs, CallPermissionKind.MICROPHONE).isPermanentlyDenied,
        )

        clearCallPermissionRequested(prefs, CallPermissionKind.MICROPHONE)
        assertFalse(shouldShowCallPermissionRationaleBeforeRequest(null, prefs, CallPermissionKind.MICROPHONE))

        markCallPermissionRequested(prefs, CallPermissionKind.CAMERA)
        assertTrue(shouldShowCallPermissionRationaleBeforeRequest(null, prefs, CallPermissionKind.CAMERA))
        clearCallPermissionRequested(prefs, CallPermissionKind.CAMERA)
        assertFalse(shouldShowCallPermissionRationaleBeforeRequest(null, prefs, CallPermissionKind.CAMERA))
    }

    @Test
    fun cameraRationaleDialog_showsExpectedCopy() {
        var retried = false
        composeRule.setContent {
            MaterialTheme {
                CallPermissionRationaleDialog(
                    state =
                        CallPermissionRationaleState(
                            kind = CallPermissionKind.CAMERA,
                            isPermanentlyDenied = false,
                        ),
                    onDismiss = {},
                    onOpenSettings = {},
                    onRetryPermission = { retried = true },
                )
            }
        }

        composeRule.onNodeWithTag("call_permission_rationale_dialog").assertIsDisplayed()
        composeRule.onNodeWithText("Camera Permission Required").assertIsDisplayed()
        composeRule.onNodeWithText("Try Again").assertIsDisplayed().performClick()
        assertTrue(retried)
    }
}
