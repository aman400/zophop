package dev.zophop.network

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dev.zophop.p2p.P2pServiceManager
import dev.zophop.worker.ForwardingManager
import dev.zophop.worker.WorkflowQueueManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import javax.inject.Inject

@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(manifest = Config.NONE, application = HiltTestApplication::class)
class ConnectivityMonitorTest {
    @get:Rule
    val hiltRule = HiltAndroidRule(this)

    @Inject
    lateinit var forwardingManager: ForwardingManager

    @Inject
    lateinit var workflowQueueManager: WorkflowQueueManager

    @Inject
    lateinit var p2pServiceManager: P2pServiceManager

    private lateinit var appContext: Application

    @Before
    fun setUp() {
        hiltRule.inject()
        appContext = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun testRegisterAndUnregisterLifecycleClearsNetworkCallbacks() {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val shadowCm = Shadows.shadowOf(cm)
        val initialCount = shadowCm.networkCallbacks.size

        val monitor =
            ConnectivityMonitor(
                context = appContext,
                forwardingManager = forwardingManager,
                workflowQueueManager = workflowQueueManager,
                p2pServiceManager = p2pServiceManager,
            )
        monitor.register()
        assertEquals(initialCount + 2, shadowCm.networkCallbacks.size)

        // Repeated register() is a no-op
        monitor.register()
        assertEquals(initialCount + 2, shadowCm.networkCallbacks.size)

        monitor.unregister()
        assertEquals(initialCount, shadowCm.networkCallbacks.size)
        assertTrue(shadowCm.networkCallbacks.size == initialCount)
    }
}
