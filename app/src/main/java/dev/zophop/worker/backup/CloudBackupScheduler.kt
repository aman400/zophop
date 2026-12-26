package dev.zophop.worker.backup

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

enum class CloudBackupFrequency {
    OFF,
    DAILY,
    WEEKLY,
}

object CloudBackupScheduler {
    const val PERIODIC_WORK_NAME = "zophop_cloud_backup_periodic"
    const val ONE_TIME_WORK_NAME = "zophop_cloud_backup_manual"

    fun schedulePeriodic(
        context: Context,
        frequency: CloudBackupFrequency,
        wifiOnly: Boolean,
        policy: ExistingPeriodicWorkPolicy = ExistingPeriodicWorkPolicy.UPDATE,
    ) {
        val wm = WorkManager.getInstance(context.applicationContext)
        if (frequency == CloudBackupFrequency.OFF) {
            wm.cancelUniqueWork(PERIODIC_WORK_NAME)
            return
        }
        val intervalDays = if (frequency == CloudBackupFrequency.DAILY) 1L else 7L
        val constraints =
            Constraints.Builder()
                .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()
        val request =
            PeriodicWorkRequestBuilder<CloudBackupWorker>(intervalDays, TimeUnit.DAYS)
                .setConstraints(constraints)
                .build()
        wm.enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            policy,
            request,
        )
    }

    fun ensurePeriodicFromPrefs(context: Context) {
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(CloudBackupPrefs.PREFS_NAME, Context.MODE_PRIVATE)
        val freq =
            runCatching {
                CloudBackupFrequency.valueOf(
                    prefs.getString(CloudBackupPrefs.KEY_SCHEDULE_FREQ, CloudBackupFrequency.OFF.name).orEmpty(),
                )
            }.getOrDefault(CloudBackupFrequency.OFF)
        val hasCreds =
            prefs.getString(CloudBackupPrefs.KEY_SESSION_TOKEN_ENC, "").orEmpty().isNotBlank() &&
                prefs.getString(CloudBackupPrefs.KEY_CACHED_BRK_ENC, "").orEmpty().isNotBlank()
        if (freq == CloudBackupFrequency.OFF || !hasCreds) {
            cancelPeriodic(appContext)
            return
        }
        val wifiOnly = prefs.getBoolean(CloudBackupPrefs.KEY_WIFI_ONLY, true)
        schedulePeriodic(appContext, freq, wifiOnly, policy = ExistingPeriodicWorkPolicy.KEEP)
    }

    fun cancelPeriodic(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(PERIODIC_WORK_NAME)
    }

    fun triggerManualBackup(
        context: Context,
        wifiOnly: Boolean = false,
    ) {
        val wm = WorkManager.getInstance(context.applicationContext)
        val constraints =
            Constraints.Builder()
                .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .build()
        val request =
            OneTimeWorkRequestBuilder<CloudBackupWorker>()
                .setConstraints(constraints)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .setInputData(workDataOf("is_manual" to true))
                .build()
        wm.enqueueUniqueWork(
            ONE_TIME_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    fun cancelManualBackup(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(ONE_TIME_WORK_NAME)
    }
}
