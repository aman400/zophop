package dev.zophop.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

internal const val UI_PREFS_NAME = "zophop_ui_prefs"
internal const val KEY_NOTIF_PERMISSION_REQUESTED = "notif_permission_requested"

internal fun shouldShowNotificationPermissionRationale(
    context: Context,
    activity: Activity?,
    uiPrefs: SharedPreferences,
): Boolean {
    val runtimeNotifGrantedOnTiramisu =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
    val systemDisabledOnly =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            (runtimeNotifGrantedOnTiramisu && !NotificationManagerCompat.from(context).areNotificationsEnabled())
    val shouldShowSystemRationale =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            activity?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) == true
    val hasRequestedBefore = uiPrefs.getBoolean(KEY_NOTIF_PERMISSION_REQUESTED, false)
    return systemDisabledOnly || shouldShowSystemRationale || hasRequestedBefore
}

internal fun openAppNotificationSettings(context: Context) {
    try {
        val intent =
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
        context.startActivity(intent)
    } catch (_: Exception) {
        try {
            val intent =
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", context.packageName, null)
                }
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }
}

@Composable
internal fun NotificationPermissionRationaleDialog(
    message: String =
        "To display live execution alerts when background workflows run, please enable notifications and notification listener access in the app's settings.",
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Notification Permission Required") },
        text = { Text(message) },
        confirmButton = {
            Button(onClick = onOpenSettings) {
                Text("Open Settings")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
