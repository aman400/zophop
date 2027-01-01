package dev.zophop.ui

import android.Manifest
import android.app.NotificationManager
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.Surface
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentActivity
import dagger.hilt.android.AndroidEntryPoint
import dev.zophop.core.ui.AppThemeMode
import dev.zophop.core.ui.AppThemePalette
import dev.zophop.core.ui.AppTimeFormat
import dev.zophop.core.ui.resolveDarkTheme
import dev.zophop.domain.engine.executors.ChatNotificationHelper
import dev.zophop.feature.calls.domain.CallCoordinator
import dev.zophop.feature.calls.ui.hasFullScreenCallIntentPermission
import dev.zophop.feature.calls.ui.openFullScreenIntentSettings
import dev.zophop.feature.chat.domain.ChatsViewModel
import dev.zophop.feature.location.engine.LiveLocationCoordinator
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : FragmentActivity() {
    @Inject
    lateinit var callCoordinator: CallCoordinator

    @Inject
    lateinit var liveLocationCoordinator: LiveLocationCoordinator

    private val viewModel: MainViewModel by viewModels()
    private val chatsViewModel: ChatsViewModel by viewModels()

    private var hasSmsPermission by mutableStateOf(false)
    private var hasNotificationPermission by mutableStateOf(false)
    private var hasFullScreenIntentPermission by mutableStateOf(true)

    private val smsPermissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { isGranted ->
            hasSmsPermission = isGranted
        }

    private val notificationPermissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { isGranted ->
            hasNotificationPermission =
                isGranted &&
                NotificationManagerCompat.from(this).areNotificationsEnabled()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }

        // Apply FLAG_SECURE only in release builds to allow screen inspection during debug
        val isDebug = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (!isDebug) {
            window.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE,
            )
        }

        // Initialize ViewModels before first composition so theme and initial Room loads start immediately.
        val mainViewModel = viewModel
        val initialChatsViewModel = chatsViewModel
        val splashStartElapsedMs = SystemClock.elapsedRealtime()
        splashScreen.setKeepOnScreenCondition {
            val elapsedMs = SystemClock.elapsedRealtime() - splashStartElapsedMs
            val initialDataReady =
                initialChatsViewModel.isInitialThreadsLoaded.value &&
                    initialChatsViewModel.isInitialCredentialsLoaded.value
            !initialDataReady && elapsedMs < MAX_SPLASH_HOLD_MS
        }

        checkPermissions()
        handleIntent(intent)

        setContent {
            val uiState by mainViewModel.uiState.collectAsState()
            val themeMode = AppThemeMode.fromId(uiState.themeMode)
            val themePalette = AppThemePalette.fromId(uiState.themePalette)
            val timeFormat = AppTimeFormat.fromId(uiState.timeFormat)
            val isDark = resolveDarkTheme(themeMode)
            val view = LocalView.current
            if (!view.isInEditMode) {
                SideEffect {
                    WindowCompat.getInsetsController(window, view).apply {
                        isAppearanceLightStatusBars = !isDark
                        isAppearanceLightNavigationBars = !isDark
                    }
                }
            }

            ZopHopTheme(
                themeMode = themeMode,
                themePalette = themePalette,
                timeFormat = timeFormat,
            ) {
                Surface {
                    MainAppScreen(
                        viewModel = viewModel,
                        chatsViewModel = chatsViewModel,
                        callCoordinator = callCoordinator,
                        hasSmsPermission = hasSmsPermission,
                        onRequestSmsPermission = {
                            smsPermissionLauncher.launch(Manifest.permission.RECEIVE_SMS)
                        },
                        hasNotificationPermission = hasNotificationPermission,
                        onRequestNotificationPermission = {
                            if (Build.VERSION.SDK_INT >= 33) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                        hasFullScreenIntentPermission = hasFullScreenIntentPermission,
                        onRequestFullScreenIntentPermission = {
                            openFullScreenIntentSettings(this@MainActivity)
                        },
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.resumePendingQueue()
        viewModel.syncP2pListenerAndService()
    }

    override fun onResume() {
        super.onResume()
        checkPermissions()
        viewModel.checkPermissionsAndStatus()
        liveLocationCoordinator.onAppResume()
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun isPairingDeepLinkUri(uri: android.net.Uri?): Boolean {
        val schemeMatches = uri?.scheme.equals("zophop", ignoreCase = true)
        val hostMatches = uri?.host.equals("p2p", ignoreCase = true)
        val pathMatches = uri?.path?.startsWith("/pair", ignoreCase = true) == true
        return schemeMatches && hostMatches && pathMatches
    }

    private fun handleIntent(intent: android.content.Intent?) {
        val action = intent?.action
        val dataUri = intent?.data
        if (action == android.content.Intent.ACTION_VIEW && isPairingDeepLinkUri(dataUri)) {
            viewModel.openPairingUri(dataUri.toString())
        } else if (action == android.content.Intent.ACTION_SEND || action == android.content.Intent.ACTION_SEND_MULTIPLE) {
            val sharedUris = mutableListOf<android.net.Uri>()
            var sharedText = ""

            if (action == android.content.Intent.ACTION_SEND) {
                val streamUri =
                    IntentCompat.getParcelableExtra(
                        intent,
                        android.content.Intent.EXTRA_STREAM,
                        android.net.Uri::class.java,
                    )
                if (streamUri != null) {
                    sharedUris.add(streamUri)
                }
                val extraText = intent.getStringExtra(android.content.Intent.EXTRA_TEXT).orEmpty().trim()
                if (extraText.isNotBlank()) {
                    sharedText = extraText
                }
            } else {
                val streamUris =
                    IntentCompat.getParcelableArrayListExtra(
                        intent,
                        android.content.Intent.EXTRA_STREAM,
                        android.net.Uri::class.java,
                    )
                if (!streamUris.isNullOrEmpty()) {
                    sharedUris.addAll(streamUris.filterNotNull())
                }
            }

            val directChatId = intent.getStringExtra(ChatNotificationHelper.EXTRA_OPEN_CHAT_ID).orEmpty()
            val directChatTitle = intent.getStringExtra(ChatNotificationHelper.EXTRA_OPEN_CHAT_TITLE).orEmpty()

            if (directChatId.isNotBlank()) {
                viewModel.openChatThread(directChatId, directChatTitle.ifBlank { directChatId })
            }

            if (sharedUris.isNotEmpty() || sharedText.isNotBlank()) {
                viewModel.handleIncomingShare(sharedUris, sharedText)
                return
            }
        }

        val workflowId = intent?.getStringExtra("open_workflow_id")
        val notificationId = intent?.getIntExtra("notification_id", -1) ?: -1
        val chatNotificationId = intent?.getIntExtra(ChatNotificationHelper.EXTRA_CHAT_NOTIFICATION_ID, -1) ?: -1
        val nm = getSystemService(NOTIFICATION_SERVICE) as? NotificationManager
        if (notificationId != -1) {
            nm?.cancel(notificationId)
        }
        val chatId = intent?.getStringExtra(ChatNotificationHelper.EXTRA_OPEN_CHAT_ID)
        if (!chatId.isNullOrBlank()) {
            val chatTitle = intent.getStringExtra(ChatNotificationHelper.EXTRA_OPEN_CHAT_TITLE).orEmpty()
            ChatNotificationHelper.cancelChatNotifications(
                context = this,
                identifiers = listOf(chatId, chatTitle),
                explicitNotificationId = chatNotificationId,
                preserveActiveBubbles = true,
            )
            viewModel.openChatThread(chatId, chatTitle)
            return
        }
        if (chatNotificationId != -1) {
            nm?.cancel(chatNotificationId)
        }
        val miniAppId = intent?.getStringExtra(dev.zophop.receiver.PeriodReminderReceiver.EXTRA_OPEN_MINI_APP_ID)
        if (!miniAppId.isNullOrBlank()) {
            val openPeriodLog =
                intent.getBooleanExtra(
                    dev.zophop.receiver.PeriodReminderReceiver.EXTRA_OPEN_PERIOD_LOG,
                    false,
                )
            viewModel.openMiniApp(miniAppId, openPeriodLog = openPeriodLog)
        } else if (!workflowId.isNullOrBlank()) {
            nm?.cancel(workflowId.hashCode())
            val showActive = intent.getBooleanExtra("show_active_execution", false)
            if (showActive) {
                viewModel.navigateToExecutingWorkflow(workflowId)
            } else {
                viewModel.openWorkflowLogsById(workflowId)
            }
        }
    }

    private fun checkPermissions() {
        hasSmsPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECEIVE_SMS,
        ) == PackageManager.PERMISSION_GRANTED

        val runtimeNotifGranted =
            if (Build.VERSION.SDK_INT >= 33) {
                ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        hasNotificationPermission =
            runtimeNotifGranted &&
            NotificationManagerCompat.from(this).areNotificationsEnabled()
        hasFullScreenIntentPermission = hasFullScreenCallIntentPermission(this)
    }

    private companion object {
        private const val MAX_SPLASH_HOLD_MS = 500L
    }
}
