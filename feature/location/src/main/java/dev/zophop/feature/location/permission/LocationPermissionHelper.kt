package dev.zophop.feature.location.permission

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.zophop.feature.location.R

object LocationPermissionHelper {
    private const val ALERT_CHANNEL_ID = "live_location_alerts"
    private const val ALERT_NOTIFICATION_ID = 7310
    private const val ALERT_COOLDOWN_MS = 10 * 60 * 1000L

    @Volatile
    private var lastAlertPostedAtMs: Long = 0L

    fun hasForegroundLocationPermission(context: Context): Boolean =
        hasFineLocationPermission(context) || hasCoarseLocationPermission(context)

    fun hasFineLocationPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED

    fun hasCoarseLocationPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED

    fun hasBackgroundLocationPermission(context: Context): Boolean {
        if (!hasForegroundLocationPermission(context)) return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun hasNotificationPermission(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

    fun openAppLocationSettings(context: Context) {
        val intent =
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null),
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        runCatching { context.startActivity(intent) }
    }

    fun postPermissionRevokedNotification(
        context: Context,
        title: String,
        body: String,
        force: Boolean = false,
    ) {
        if (!hasNotificationPermission(context)) return
        val now = System.currentTimeMillis()
        if (!force && now - lastAlertPostedAtMs < ALERT_COOLDOWN_MS) return
        lastAlertPostedAtMs = now

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel =
                NotificationChannel(
                    ALERT_CHANNEL_ID,
                    "Live Location Alerts",
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = "Alerts when live location sharing pauses due to revoked permissions"
                }
            nm.createNotificationChannel(channel)
        }

        val settingsIntent =
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null),
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        val pendingIntent =
            PendingIntent.getActivity(
                context,
                ALERT_NOTIFICATION_ID,
                settingsIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        val notification =
            NotificationCompat.Builder(context, ALERT_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()

        runCatching { nm.notify(ALERT_NOTIFICATION_ID, notification) }
    }
}

class LiveLocationPermissionController(
    val requestTimedPermissions: () -> Unit,
    val requestAlwaysPermissions: () -> Unit,
)

@Composable
fun rememberLiveLocationPermissionController(
    onTimedGranted: () -> Unit,
    onAlwaysGranted: () -> Unit,
    onDenied: (isBackgroundStep: Boolean) -> Unit = {},
): LiveLocationPermissionController {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val latestTimedGranted by rememberUpdatedState(onTimedGranted)
    val latestAlwaysGranted by rememberUpdatedState(onAlwaysGranted)
    val latestDenied by rememberUpdatedState(onDenied)

    var pendingAlwaysFlow by remember { mutableStateOf(false) }
    var showBackgroundRationale by remember { mutableStateOf(false) }
    var showSettingsFallback by remember { mutableStateOf(false) }

    val backgroundLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted || LocationPermissionHelper.hasBackgroundLocationPermission(context)) {
                latestAlwaysGranted()
            } else {
                val shouldShow =
                    activity != null &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                        ActivityCompat.shouldShowRequestPermissionRationale(
                            activity,
                            Manifest.permission.ACCESS_BACKGROUND_LOCATION,
                        )
                if (!shouldShow) {
                    showSettingsFallback = true
                }
                latestDenied(true)
            }
        }

    val foregroundLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (LocationPermissionHelper.hasForegroundLocationPermission(context)) {
                if (pendingAlwaysFlow) {
                    pendingAlwaysFlow = false
                    if (LocationPermissionHelper.hasBackgroundLocationPermission(context)) {
                        latestAlwaysGranted()
                    } else {
                        showBackgroundRationale = true
                    }
                } else {
                    latestTimedGranted()
                }
            } else {
                pendingAlwaysFlow = false
                latestDenied(false)
            }
        }

    if (showBackgroundRationale) {
        AlertDialog(
            onDismissRequest = {
                showBackgroundRationale = false
                latestDenied(true)
            },
            title = { Text("Allow Background Location") },
            text = {
                Text(
                    "Always-On location sharing lets trusted peers check your location even when ZopHop is in the background. Choose \"Allow all the time\" on the next screen.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showBackgroundRationale = false
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            backgroundLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                        } else {
                            latestAlwaysGranted()
                        }
                    },
                ) {
                    Text("Continue")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showBackgroundRationale = false
                        latestDenied(true)
                    },
                ) {
                    Text("Not Now")
                }
            },
        )
    }

    if (showSettingsFallback) {
        AlertDialog(
            onDismissRequest = { showSettingsFallback = false },
            title = { Text("Enable \"Allow all the time\"") },
            text = {
                Text(
                    "Background location permission must be enabled in App Settings -> Permissions -> Location -> Allow all the time.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSettingsFallback = false
                        LocationPermissionHelper.openAppLocationSettings(context)
                    },
                ) {
                    Text("Open Settings")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSettingsFallback = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    return remember(context, activity) {
        LiveLocationPermissionController(
            requestTimedPermissions = {
                pendingAlwaysFlow = false
                if (LocationPermissionHelper.hasForegroundLocationPermission(context)) {
                    latestTimedGranted()
                } else {
                    val perms =
                        buildList {
                            add(Manifest.permission.ACCESS_FINE_LOCATION)
                            add(Manifest.permission.ACCESS_COARSE_LOCATION)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                !LocationPermissionHelper.hasNotificationPermission(context)
                            ) {
                                add(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                    foregroundLauncher.launch(perms.toTypedArray())
                }
            },
            requestAlwaysPermissions = {
                if (LocationPermissionHelper.hasBackgroundLocationPermission(context)) {
                    latestAlwaysGranted()
                } else if (LocationPermissionHelper.hasForegroundLocationPermission(context)) {
                    showBackgroundRationale = true
                } else {
                    pendingAlwaysFlow = true
                    val perms =
                        buildList {
                            add(Manifest.permission.ACCESS_FINE_LOCATION)
                            add(Manifest.permission.ACCESS_COARSE_LOCATION)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                !LocationPermissionHelper.hasNotificationPermission(context)
                            ) {
                                add(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                    foregroundLauncher.launch(perms.toTypedArray())
                }
            },
        )
    }
}
