package dev.zophop.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.zophop.core.ui.ZopHopTheme
import dev.zophop.core.ui.components.UI_PREFS_NAME
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.ui.chats.AttachmentPrepResult
import dev.zophop.ui.chats.ChatAttachmentHelper
import dev.zophop.ui.chats.ChatDetailScreen
import dev.zophop.ui.chats.ChatPermissionKind
import dev.zophop.ui.chats.ChatPermissionRationaleDialog
import dev.zophop.ui.chats.ChatPermissionRationaleState
import dev.zophop.ui.chats.ConnectedChatDevice
import dev.zophop.ui.chats.clearChatPermissionRequested
import dev.zophop.ui.chats.markChatPermissionRequested
import dev.zophop.ui.chats.resolveChatPermissionRejectionState
import dev.zophop.ui.chats.shouldShowChatPermissionRationaleBeforeRequest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], application = TestApp::class)
class ChatPermissionRationaleUiTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var application: Application

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        application
            .getSharedPreferences(UI_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    private fun testPeer(): ConnectedChatDevice =
        ConnectedChatDevice(
            peer =
                P2pPeerConfig(
                    peerId = "peer_b",
                    name = "Phone B",
                    deviceName = "Phone B",
                    primaryEndpoint = "https://127.0.0.1:8443",
                    sharedSecret = "secret",
                ),
            displayName = "Phone B",
            chatId = "phone b",
            isMdnsNearby = false,
            isOnline = true,
            endpointLabel = "127.0.0.1:8443",
            lastSeenAt = 1_700_000_000_000L,
        )

    private fun sampleMessages(): List<ChatMessageEntity> =
        listOf(
            ChatMessageEntity(
                id = "m1",
                chatId = "phone b",
                chatTitle = "Phone B",
                sender = "Phone B",
                body = "Hi there",
                direction = ChatDirection.INCOMING,
                timestamp = 1_700_000_000_000L,
            ),
        )

    private fun fakeRegistryOwner(
        onPermissionRequest: (List<String>) -> Unit,
        nextPermissionResult: (List<String>) -> Boolean = { false },
        onDocumentPickerLaunch: (() -> Uri?)? = null,
    ): ActivityResultRegistryOwner =
        object : ActivityResultRegistryOwner {
            override val activityResultRegistry: ActivityResultRegistry =
                object : ActivityResultRegistry() {
                    override fun <I, O> onLaunch(
                        requestCode: Int,
                        contract: ActivityResultContract<I, O>,
                        input: I,
                        options: ActivityOptionsCompat?,
                    ) {
                        when (contract) {
                            is ActivityResultContracts.RequestPermission -> {
                                val perm = input as String
                                onPermissionRequest(listOf(perm))
                                dispatchResult(requestCode, nextPermissionResult(listOf(perm)))
                            }
                            is ActivityResultContracts.RequestMultiplePermissions -> {
                                val perms = (input as Array<*>).map { it.toString() }
                                onPermissionRequest(perms)
                                val granted = nextPermissionResult(perms)
                                dispatchResult(requestCode, perms.associateWith { granted })
                            }
                            is ActivityResultContracts.OpenDocument -> {
                                val picked = onDocumentPickerLaunch?.invoke()
                                dispatchResult(requestCode, picked)
                            }
                        }
                    }
                }
        }

    @Test
    fun cameraPermission_rejectedOnce_showsRationaleWithTryAgainAndSettings_andRetryRePrompts() {
        val requestedPerms = mutableListOf<List<String>>()
        Shadows.shadowOf(application.packageManager)
            .setShouldShowRequestPermissionRationale(Manifest.permission.CAMERA, false)

        val fakeOwner =
            fakeRegistryOwner(
                onPermissionRequest = { perms ->
                    requestedPerms += perms
                    Shadows.shadowOf(application.packageManager)
                        .setShouldShowRequestPermissionRationale(Manifest.permission.CAMERA, true)
                },
                nextPermissionResult = { false },
            )

        composeTestRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides fakeOwner) {
                ZopHopTheme {
                    ChatDetailScreen(
                        chatId = "phone b",
                        chatTitle = "Phone B",
                        messages = sampleMessages(),
                        connectedDevice = testPeer(),
                        onSendMessageWithReply = { _, _ -> },
                        onSendRichMessage = { _, _, _, _, _ -> },
                        onBack = {},
                        onMarkAsRead = {},
                        onDeleteMessage = {},
                        onDeleteChat = {},
                    )
                }
            }
        }

        // First click on quick camera triggers native CAMERA prompt, which rejects -> shows rationale immediately
        composeTestRule.onNodeWithContentDescription("Quick camera").performClick()
        composeTestRule.waitForIdle()

        assertEquals(1, requestedPerms.size)
        assertEquals(listOf(Manifest.permission.CAMERA), requestedPerms.first())
        composeTestRule.onNodeWithTag("chat_permission_rationale_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText("Camera Permission Required").assertIsDisplayed()
        composeTestRule.onNodeWithText("Try Again").assertIsDisplayed()
        composeTestRule.onNodeWithText("Open Settings").assertIsDisplayed()

        // Tapping "Try Again" re-launches the native CAMERA permission prompt
        composeTestRule.onNodeWithText("Try Again").performClick()
        composeTestRule.waitForIdle()
        assertEquals(2, requestedPerms.size)
    }

    @Test
    fun cameraPermission_permanentlyDenied_showsOpenSettingsOnly_andLaunchesSettingsIntent() {
        val requestedPerms = mutableListOf<List<String>>()
        Shadows.shadowOf(application.packageManager)
            .setShouldShowRequestPermissionRationale(Manifest.permission.CAMERA, false)

        val fakeOwner =
            fakeRegistryOwner(
                onPermissionRequest = { requestedPerms += it },
                nextPermissionResult = { false },
            )

        composeTestRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides fakeOwner) {
                ZopHopTheme {
                    ChatDetailScreen(
                        chatId = "phone b",
                        chatTitle = "Phone B",
                        messages = sampleMessages(),
                        connectedDevice = testPeer(),
                        onSendMessageWithReply = { _, _ -> },
                        onSendRichMessage = { _, _, _, _, _ -> },
                        onBack = {},
                        onMarkAsRead = {},
                        onDeleteMessage = {},
                        onDeleteChat = {},
                    )
                }
            }
        }

        // First tap via attachment sheet Camera -> denied permanently -> shows Open Settings without Try Again
        composeTestRule.onNodeWithContentDescription("Attach media or share").performClick()
        composeTestRule.onNodeWithText("Camera").performClick()
        composeTestRule.waitForIdle()

        assertEquals(1, requestedPerms.size)
        composeTestRule.onNodeWithTag("chat_permission_rationale_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText("Camera Permission Required").assertIsDisplayed()
        composeTestRule.onNodeWithText("Try Again").assertDoesNotExist()
        composeTestRule.onNodeWithText("Open Settings").assertIsDisplayed()

        // Tapping Cancel then tapping Camera again shows rationale without re-invoking native prompt
        composeTestRule.onNodeWithText("Cancel").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("Quick camera").performClick()
        composeTestRule.waitForIdle()

        assertEquals(1, requestedPerms.size)
        composeTestRule.onNodeWithText("Open Settings").performClick()
        composeTestRule.waitForIdle()

        val startedIntent = Shadows.shadowOf(application).nextStartedActivity
        assertNotNull(startedIntent)
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, startedIntent.action)
    }

    @Test
    fun locationPermission_rejected_showsRationaleAndManualFallbackOpensLocationSheet() {
        val requestedPerms = mutableListOf<List<String>>()
        Shadows.shadowOf(application.packageManager)
            .setShouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION, false)

        val fakeOwner =
            fakeRegistryOwner(
                onPermissionRequest = { perms ->
                    requestedPerms += perms
                    Shadows.shadowOf(application.packageManager)
                        .setShouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION, true)
                },
                nextPermissionResult = { false },
            )

        composeTestRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides fakeOwner) {
                ZopHopTheme {
                    ChatDetailScreen(
                        chatId = "phone b",
                        chatTitle = "Phone B",
                        messages = sampleMessages(),
                        connectedDevice = testPeer(),
                        onSendMessageWithReply = { _, _ -> },
                        onSendRichMessage = { _, _, _, _, _ -> },
                        onBack = {},
                        onMarkAsRead = {},
                        onDeleteMessage = {},
                        onDeleteChat = {},
                    )
                }
            }
        }

        composeTestRule.onNodeWithContentDescription("Attach media or share").performClick()
        composeTestRule.onNodeWithText("Location").performClick()
        composeTestRule.waitForIdle()

        assertEquals(1, requestedPerms.size)
        assertTrue(requestedPerms.first().contains(Manifest.permission.ACCESS_FINE_LOCATION))
        assertTrue(requestedPerms.first().contains(Manifest.permission.ACCESS_COARSE_LOCATION))
        composeTestRule.onNodeWithTag("chat_permission_rationale_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText("Location Permission Required").assertIsDisplayed()
        composeTestRule.onNodeWithText("Enter Manually").assertIsDisplayed()

        composeTestRule.onNodeWithText("Enter Manually").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Send Location").assertIsDisplayed()
        composeTestRule.onNodeWithText("Edit label or coordinates").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Latitude").assertIsDisplayed()
    }

    @Test
    fun contactsPermission_rejected_showsRationaleAndManualFallbackOpensContactSheet() {
        val requestedPerms = mutableListOf<List<String>>()
        Shadows.shadowOf(application.packageManager)
            .setShouldShowRequestPermissionRationale(Manifest.permission.READ_CONTACTS, false)

        val fakeOwner =
            fakeRegistryOwner(
                onPermissionRequest = { requestedPerms += it },
                nextPermissionResult = { false },
            )

        composeTestRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides fakeOwner) {
                ZopHopTheme {
                    ChatDetailScreen(
                        chatId = "phone b",
                        chatTitle = "Phone B",
                        messages = sampleMessages(),
                        connectedDevice = testPeer(),
                        onSendMessageWithReply = { _, _ -> },
                        onSendRichMessage = { _, _, _, _, _ -> },
                        onBack = {},
                        onMarkAsRead = {},
                        onDeleteMessage = {},
                        onDeleteChat = {},
                    )
                }
            }
        }

        composeTestRule.onNodeWithContentDescription("Attach media or share").performClick()
        composeTestRule.onNodeWithText("Contact").performClick()
        composeTestRule.waitForIdle()

        assertEquals(1, requestedPerms.size)
        assertEquals(listOf(Manifest.permission.READ_CONTACTS), requestedPerms.first())
        composeTestRule.onNodeWithTag("chat_permission_rationale_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText("Contacts Permission Required").assertIsDisplayed()
        composeTestRule.onNodeWithText("Open Settings").assertIsDisplayed()
        composeTestRule.onNodeWithText("Enter Manually").assertIsDisplayed()

        composeTestRule.onNodeWithText("Enter Manually").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Share Contact").assertIsDisplayed()
        composeTestRule.onNodeWithText("Phone number").assertIsDisplayed()
    }

    @Test
    fun filesAccess_securityExceptionWhenOpeningPicker_showsFilesRationaleDialog() {
        val fakeOwner =
            fakeRegistryOwner(
                onPermissionRequest = {},
                onDocumentPickerLaunch = {
                    throw SecurityException("Storage permission denied by system")
                },
            )

        composeTestRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides fakeOwner) {
                ZopHopTheme {
                    ChatDetailScreen(
                        chatId = "phone b",
                        chatTitle = "Phone B",
                        messages = sampleMessages(),
                        connectedDevice = testPeer(),
                        onSendMessageWithReply = { _, _ -> },
                        onSendRichMessage = { _, _, _, _, _ -> },
                        onBack = {},
                        onMarkAsRead = {},
                        onDeleteMessage = {},
                        onDeleteChat = {},
                    )
                }
            }
        }

        composeTestRule.onNodeWithContentDescription("Attach media or share").performClick()
        composeTestRule.onNodeWithText("File").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("chat_permission_rationale_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText("Files & Storage Access Required").assertIsDisplayed()
        composeTestRule.onNodeWithText("Try Again").assertIsDisplayed()
        composeTestRule.onNodeWithText("Open Settings").assertIsDisplayed()
    }

    @Test
    fun photosAndFiles_securityExceptionInAttachmentHelper_flagsPermissionError() =
        runBlocking {
            val forbiddenProvider =
                object : android.content.ContentProvider() {
                    override fun onCreate(): Boolean = true

                    override fun query(
                        uri: Uri,
                        projection: Array<out String>?,
                        selection: String?,
                        selectionArgs: Array<out String>?,
                        sortOrder: String?,
                    ): android.database.Cursor = throw SecurityException("Permission denied for provider")

                    override fun getType(uri: Uri): String? = null

                    override fun insert(
                        uri: Uri,
                        values: android.content.ContentValues?,
                    ): Uri? = null

                    override fun delete(
                        uri: Uri,
                        selection: String?,
                        selectionArgs: Array<out String>?,
                    ): Int = 0

                    override fun update(
                        uri: Uri,
                        values: android.content.ContentValues?,
                        selection: String?,
                        selectionArgs: Array<out String>?,
                    ): Int = 0

                    override fun openFile(
                        uri: Uri,
                        mode: String,
                    ): android.os.ParcelFileDescriptor = throw SecurityException("Permission denied opening stream")
                }
            org.robolectric.shadows.ShadowContentResolver.registerProviderInternal(
                "dev.zophop.forbidden.provider",
                forbiddenProvider,
            )
            val badFileRes =
                ChatAttachmentHelper.prepareFileFromUri(
                    application,
                    Uri.parse("content://dev.zophop.forbidden.provider/item/1"),
                )
            assertTrue(badFileRes is AttachmentPrepResult.Failure)
            assertTrue((badFileRes as AttachmentPrepResult.Failure).isPermissionError)

            val badPhotoRes =
                ChatAttachmentHelper.preparePhotoFromUri(
                    application,
                    Uri.parse("content://dev.zophop.forbidden.provider/photo/1"),
                )
            assertTrue(badPhotoRes is AttachmentPrepResult.Failure)
            assertTrue((badPhotoRes as AttachmentPrepResult.Failure).isPermissionError)
        }

    @Test
    fun chatPermissionRationaleDialog_rendersPhotosCopyAndActions() {
        var retried = false
        var settingsOpened = false
        composeTestRule.setContent {
            ZopHopTheme {
                ChatPermissionRationaleDialog(
                    state =
                        ChatPermissionRationaleState(
                            kind = ChatPermissionKind.PHOTOS,
                            isPermanentlyDenied = false,
                            customReason = "Permission denied while reading selected photo",
                        ),
                    onDismiss = {},
                    onOpenSettings = { settingsOpened = true },
                    onRetryPermission = { retried = true },
                )
            }
        }

        composeTestRule.onNodeWithText("Photos Access Required").assertIsDisplayed()
        composeTestRule.onNodeWithText("Permission denied while reading selected photo").assertIsDisplayed()
        composeTestRule.onNodeWithText("Try Again").performClick()
        assertTrue(retried)
        composeTestRule.onNodeWithText("Open Settings").performClick()
        assertTrue(settingsOpened)
    }

    @Test
    fun chatPermissionHelper_stateMachineTracksRequestAndClearCorrectly() {
        val prefs = application.getSharedPreferences(UI_PREFS_NAME, Context.MODE_PRIVATE)
        val activity = composeTestRule.activity
        Shadows.shadowOf(application.packageManager)
            .setShouldShowRequestPermissionRationale(Manifest.permission.CAMERA, false)

        assertFalse(
            shouldShowChatPermissionRationaleBeforeRequest(
                activity = activity,
                uiPrefs = prefs,
                kind = ChatPermissionKind.CAMERA,
                permissions = listOf(Manifest.permission.CAMERA),
            ),
        )

        markChatPermissionRequested(prefs, ChatPermissionKind.CAMERA)
        assertTrue(
            shouldShowChatPermissionRationaleBeforeRequest(
                activity = activity,
                uiPrefs = prefs,
                kind = ChatPermissionKind.CAMERA,
                permissions = listOf(Manifest.permission.CAMERA),
            ),
        )
        assertTrue(
            resolveChatPermissionRejectionState(
                activity = activity,
                uiPrefs = prefs,
                kind = ChatPermissionKind.CAMERA,
                permissions = listOf(Manifest.permission.CAMERA),
            ).isPermanentlyDenied,
        )

        clearChatPermissionRequested(prefs, ChatPermissionKind.CAMERA)
        assertFalse(
            shouldShowChatPermissionRationaleBeforeRequest(
                activity = activity,
                uiPrefs = prefs,
                kind = ChatPermissionKind.CAMERA,
                permissions = listOf(Manifest.permission.CAMERA),
            ),
        )
    }

    @Test
    fun qrScannerCameraPermission_rejected_showsRationaleDialog() {
        val requestedPerms = mutableListOf<List<String>>()
        Shadows.shadowOf(application.packageManager)
            .setShouldShowRequestPermissionRationale(Manifest.permission.CAMERA, false)

        val fakeOwner =
            fakeRegistryOwner(
                onPermissionRequest = { perms ->
                    requestedPerms += perms
                    Shadows.shadowOf(application.packageManager)
                        .setShouldShowRequestPermissionRationale(Manifest.permission.CAMERA, true)
                },
                nextPermissionResult = { false },
            )

        composeTestRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides fakeOwner) {
                ZopHopTheme {
                    dev.zophop.ui.p2p.CameraXQrScannerSection(
                        onQrCodeDetected = {},
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("Allow Camera").performClick()
        composeTestRule.waitForIdle()

        assertEquals(1, requestedPerms.size)
        composeTestRule.onNodeWithTag("chat_permission_rationale_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText("Camera Permission Required").assertIsDisplayed()
        composeTestRule.onNodeWithText("Try Again").assertIsDisplayed()
        composeTestRule.onNodeWithText("Open Settings").assertIsDisplayed()
    }
}
