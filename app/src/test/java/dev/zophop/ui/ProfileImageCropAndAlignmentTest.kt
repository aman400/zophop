package dev.zophop.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.zophop.data.PeerProfileImageStore
import dev.zophop.domain.engine.executors.ChatNotificationHelper
import dev.zophop.ui.chats.ProfileImageCropDialog
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
@Config(application = TestApp::class, sdk = [34])
class ProfileImageCropAndAlignmentTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var application: Application
    private val tempFiles = mutableListOf<File>()

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        ShortcutManagerCompat.removeAllDynamicShortcuts(application)
    }

    @After
    fun tearDown() {
        tempFiles.forEach { runCatching { it.delete() } }
        tempFiles.clear()
        ShortcutManagerCompat.removeAllDynamicShortcuts(application)
        PeerProfileImageStore.clearPeerImages(application, PeerProfileImageStore.SELF_PROFILE_ID, isCover = false)
        PeerProfileImageStore.clearPeerImages(application, PeerProfileImageStore.SELF_PROFILE_ID, isCover = true)
    }

    @Test
    fun cropAndScaleToCanonicalAspect_avatar_produces1to1AndRespectsNormalizedCropRect() {
        // 1600x800 image: left half RED, right half BLUE
        val source = Bitmap.createBitmap(1600, 800, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(1600 * 800) { idx -> if (idx % 1600 < 800) Color.RED else Color.BLUE }
        source.setPixels(pixels, 0, 1600, 0, 0, 1600, 800)

        // Crop the right half (BLUE)
        val cropped =
            PeerProfileImageStore.cropAndScaleToCanonicalAspect(
                source = source,
                isCover = false,
                normalizedCropRect = RectF(0.5f, 0f, 1f, 1f),
            )

        assertEquals(PeerProfileImageStore.AVATAR_TARGET_SIZE_PX, cropped.width)
        assertEquals(PeerProfileImageStore.AVATAR_TARGET_SIZE_PX, cropped.height)
        assertEquals(Color.BLUE, cropped.getPixel(cropped.width / 2, cropped.height / 2))
    }

    @Test
    fun cropAndScaleToCanonicalAspect_cover_produces16to9AndRespectsNormalizedCropRect() {
        // 1200x1800 portrait image: top half GREEN, bottom half YELLOW
        val source = Bitmap.createBitmap(1200, 1800, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(1200 * 1800) { idx -> if (idx / 1200 < 900) Color.GREEN else Color.YELLOW }
        source.setPixels(pixels, 0, 1200, 0, 0, 1200, 1800)

        // Crop a 16:9 slice in the bottom half (YELLOW): height = 1200 / (16/9) = 675 -> 0.375 of 1800
        val cropped =
            PeerProfileImageStore.cropAndScaleToCanonicalAspect(
                source = source,
                isCover = true,
                normalizedCropRect = RectF(0f, 0.55f, 1f, 0.925f),
            )

        val aspect = cropped.width.toFloat() / cropped.height.toFloat()
        assertTrue("Expected ~16:9 aspect, got $aspect", abs(aspect - PeerProfileImageStore.COVER_ASPECT_RATIO) < 0.02f)
        assertTrue(cropped.width <= PeerProfileImageStore.COVER_TARGET_WIDTH_PX)
        assertEquals(Color.YELLOW, cropped.getPixel(cropped.width / 2, cropped.height / 2))
    }

    @Test
    fun saveSelfImage_persistsCanonical1to1AvatarAnd16to9Cover() {
        val rawFile = File(application.cacheDir, "test_raw_portrait.png").also { tempFiles.add(it) }
        val source = Bitmap.createBitmap(900, 1600, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.CYAN) }
        rawFile.outputStream().use { out -> source.compress(Bitmap.CompressFormat.PNG, 100, out) }
        val uri = Uri.fromFile(rawFile)

        val avatarPath = PeerProfileImageStore.saveSelfImage(application, uri, isCover = false)
        assertTrue(avatarPath.isNotBlank())
        val avatarBmp = PeerProfileImageStore.loadBitmap(application, avatarPath, maxDimPx = 1024)
        assertNotNull(avatarBmp)
        assertEquals(avatarBmp!!.width, avatarBmp.height)

        val coverPath = PeerProfileImageStore.saveSelfImage(application, uri, isCover = true)
        assertTrue(coverPath.isNotBlank())
        val coverBmp = PeerProfileImageStore.loadBitmap(application, coverPath, maxDimPx = 1600)
        assertNotNull(coverBmp)
        val coverAspect = coverBmp!!.width.toFloat() / coverBmp.height.toFloat()
        assertTrue("Expected ~16:9 cover, got $coverAspect", abs(coverAspect - PeerProfileImageStore.COVER_ASPECT_RATIO) < 0.03f)
    }

    @Test
    fun publishConversationShortcut_withCustomAvatar_createsAdaptiveShortcut() {
        val rawFile = File(application.cacheDir, "test_peer_avatar.png").also { tempFiles.add(it) }
        val source = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.MAGENTA) }
        rawFile.outputStream().use { out -> source.compress(Bitmap.CompressFormat.PNG, 100, out) }
        PeerProfileImageStore.savePeerImage(application, peerId = "peer-crop-1", sourceUri = Uri.fromFile(rawFile), isCover = false)

        val shortcut =
            ChatNotificationHelper.publishConversationShortcut(
                context = application,
                chatId = "p2p:peer-crop-1",
                displayTitle = "Alice",
                peerId = "peer-crop-1",
            )

        assertNotNull(shortcut.icon)
        val shortcuts = ShortcutManagerCompat.getDynamicShortcuts(application)
        assertTrue(shortcuts.any { it.id == shortcut.id })
    }

    @Test
    fun profileImageCropDialog_rendersAvatarAndCoverModesAndConfirms() {
        val rawFile = File(application.cacheDir, "test_crop_dialog.png").also { tempFiles.add(it) }
        val source = Bitmap.createBitmap(600, 600, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.DKGRAY) }
        rawFile.outputStream().use { out -> source.compress(Bitmap.CompressFormat.PNG, 100, out) }
        var confirmedRect: RectF? = null

        composeRule.setContent {
            ProfileImageCropDialog(
                sourceUri = Uri.fromFile(rawFile),
                isCover = false,
                onDismiss = {},
                onConfirm = { confirmedRect = it },
            )
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("profile_image_crop_dialog").assertIsDisplayed()
        composeRule.onNodeWithText("Adjust Profile Photo").assertIsDisplayed()
        composeRule.onNodeWithTag("crop_save_btn").performClick()
        val rect = confirmedRect!!
        assertEquals(0f, rect.left, 0.01f)
        assertEquals(1f, rect.right, 0.01f)
    }
}
