package dev.zophop.worker.backup

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Base64
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dev.zophop.R
import dev.zophop.data.DatabaseEncryption
import dev.zophop.domain.model.CredentialType
import dev.zophop.feature.backup.BackupBridge
import dev.zophop.feature.backup.BackupService
import dev.zophop.feature.backup.CloudBackupSyncEngine
import dev.zophop.feature.backup.ExportOptions
import dev.zophop.feature.backup.MediaBackupFilter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.util.Locale

/**
 * Preferences keys for encrypted local storage of cloud backup session & wrapped BRK.
 */
object CloudBackupPrefs {
    const val PREFS_NAME = "zophop_cloud_backup"
    const val KEY_SERVER_URL = "server_url"
    const val KEY_SERVER_TOKEN_ENC = "server_token_enc"
    const val KEY_HANDLE = "handle"
    const val KEY_SESSION_TOKEN_ENC = "session_token_enc"
    const val KEY_CACHED_BRK_ENC = "cached_brk_enc"
    const val KEY_MODE = "key_mode"
    const val KEY_ENVELOPE_VERSION = "envelope_version"
    const val KEY_SCHEDULE_FREQ = "schedule_freq"
    const val KEY_WIFI_ONLY = "wifi_only"
    const val KEY_INCLUDE_CHATS = "include_chats"
    const val KEY_INCLUDE_MEDIA = "include_media"
    const val KEY_INCLUDE_PHOTOS = "include_photos"
    const val KEY_INCLUDE_VIDEOS = "include_videos"
    const val KEY_INCLUDE_AUDIO = "include_audio"
    const val KEY_INCLUDE_DOCS = "include_docs"
    const val KEY_LAST_BACKUP_MS = "last_backup_ms"
    const val KEY_LAST_CHAT_BYTES = "last_chat_bytes"
    const val KEY_LAST_MEDIA_BYTES = "last_media_bytes"
    const val KEY_LAST_MESSAGE_COUNT = "last_message_count"
    const val KEY_LAST_MEDIA_COUNT = "last_media_count"
    const val KEY_LAST_BACKUP_TRIGGER = "last_backup_trigger"
    const val KEY_LAST_LOCAL_EXPORT_MS = "last_local_export_ms"
    const val KEY_LAST_LOCAL_EXPORT_SIZE_BYTES = "last_local_export_size_bytes"
    const val KEY_LAST_LOCAL_EXPORT_MESSAGES = "last_local_export_messages"
    const val KEY_LAST_LOCAL_EXPORT_MEDIA = "last_local_export_media"
    const val KEY_SELECTED_CREDENTIAL_ID = "selected_credential_id"
    const val KEY_INCLUDE_WORKFLOWS = "include_workflows"
    const val KEY_WORKFLOW_SELECTION_CUSTOM = "workflow_selection_custom"
    const val KEY_SELECTED_WORKFLOW_IDS = "selected_workflow_ids"
    const val KEY_INCLUDE_PRECONDITIONS = "include_preconditions"
    const val KEY_PRECONDITION_SELECTION_CUSTOM = "precondition_selection_custom"
    const val KEY_SELECTED_PRECONDITION_IDS = "selected_precondition_ids"
    const val KEY_INCLUDE_CREDENTIALS = "include_credentials"
    const val KEY_CREDENTIAL_SELECTION_CUSTOM = "credential_selection_custom"
    const val KEY_SELECTED_CREDENTIAL_IDS = "selected_credential_ids"
    const val KEY_INCLUDE_MINI_APPS = "include_mini_apps"
    const val KEY_MINI_APP_SELECTION_CUSTOM = "mini_app_selection_custom"
    const val KEY_SELECTED_MINI_APP_IDS = "selected_mini_app_ids"
    const val KEY_AUTO_INCLUDE_DEPS = "auto_include_deps"
}

@HiltWorker
class CloudBackupWorker
    @AssistedInject
    constructor(
        @Assisted private val context: Context,
        @Assisted params: WorkerParameters,
        private val backupBridge: BackupBridge,
        private val backupService: BackupService,
    ) : CoroutineWorker(context, params) {

        override suspend fun getForegroundInfo(): ForegroundInfo {
            ensureNotificationChannel()
            return createForegroundInfo(buildProgressNotification("Preparing backup...", 0L, 0L, 0))
        }

        override suspend fun doWork(): Result {
            ensureNotificationChannel()
            runCatching {
                setForeground(createForegroundInfo(buildProgressNotification("Preparing backup...", 0L, 0L, 0)))
            }
            setProgress(
                workDataOf(
                    KEY_PROGRESS_UPLOADED_BYTES to 0L,
                    KEY_PROGRESS_TOTAL_BYTES to 0L,
                    KEY_PROGRESS_PERCENT to 0,
                    KEY_PROGRESS_STAGE to "Preparing backup...",
                ),
            )

            val prefs = context.getSharedPreferences(CloudBackupPrefs.PREFS_NAME, Context.MODE_PRIVATE)
            val storedServerUrl = prefs.getString(CloudBackupPrefs.KEY_SERVER_URL, "").orEmpty().trim().trimEnd('/')
            val selectedCredId = prefs.getString(CloudBackupPrefs.KEY_SELECTED_CREDENTIAL_ID, "").orEmpty()
            val vaultCreds =
                runCatching { backupBridge.getCredentials() }.getOrDefault(emptyList()).filter {
                    it.type.equals(CredentialType.BLOB_AUTH, ignoreCase = true) &&
                        !it.dataMap["serverUrl"].isNullOrBlank()
                }
            val activeCred =
                vaultCreds.firstOrNull { it.id == selectedCredId } ?: vaultCreds.firstOrNull()
            val credServerUrl = activeCred?.dataMap?.get("serverUrl")?.trim()?.trimEnd('/').orEmpty()
            val credToken =
                activeCred?.dataMap?.get("token")?.trim()?.takeIf { it.isNotBlank() }?.let {
                    DatabaseEncryption.decrypt(it)
                }.orEmpty()

            val serverUrl = credServerUrl.ifBlank { storedServerUrl }
            val serverMatchesStored = storedServerUrl.isNotBlank() && storedServerUrl == serverUrl
            val encSession = prefs.getString(CloudBackupPrefs.KEY_SESSION_TOKEN_ENC, "").orEmpty()
            val storedSessionToken =
                if (encSession.isNotBlank() && serverMatchesStored) {
                    DatabaseEncryption.decrypt(encSession)
                } else {
                    ""
                }
            val sessionToken = credToken.ifBlank { storedSessionToken }
            val encBrk =
                if (serverMatchesStored) {
                    prefs.getString(CloudBackupPrefs.KEY_CACHED_BRK_ENC, "").orEmpty()
                } else {
                    ""
                }
            val brk = decodeCachedBrk(encBrk)
            val configError =
                when {
                    !serverMatchesStored && storedServerUrl.isNotBlank() && credServerUrl.isNotBlank() ->
                        "Backup server changed — unlock the backup key for $serverUrl in Vault"
                    serverUrl.isBlank() || sessionToken.isBlank() || encBrk.isBlank() ->
                        "Cloud backup not configured or locked"
                    brk == null -> "Invalid cached backup key"
                    else -> null
                }
            if (configError != null || brk == null) {
                val msg = configError ?: "Cloud backup not configured or locked"
                postStatusNotification("Cloud Backup Failed", msg)
                return Result.failure(workDataOf(KEY_ERROR to msg))
            }

            val options = buildExportOptions(prefs)
            val isManual = inputData.getBoolean("is_manual", false)
            return executeUpload(prefs, serverUrl, sessionToken, brk, options, isManual)
        }

        private fun decodeCachedBrk(encBrk: String): ByteArray? {
            if (encBrk.isBlank()) return null
            val brkB64 = DatabaseEncryption.decrypt(encBrk)
            return runCatching { Base64.decode(brkB64, Base64.NO_WRAP) }.getOrNull()
        }

        private fun buildExportOptions(prefs: android.content.SharedPreferences): ExportOptions {
            val selectedWorkflowIds = readOptionalIdSet(prefs, CloudBackupPrefs.KEY_WORKFLOW_SELECTION_CUSTOM, CloudBackupPrefs.KEY_SELECTED_WORKFLOW_IDS)
            val selectedPreconditionIds = readOptionalIdSet(prefs, CloudBackupPrefs.KEY_PRECONDITION_SELECTION_CUSTOM, CloudBackupPrefs.KEY_SELECTED_PRECONDITION_IDS)
            val selectedCredentialIds = readOptionalIdSet(prefs, CloudBackupPrefs.KEY_CREDENTIAL_SELECTION_CUSTOM, CloudBackupPrefs.KEY_SELECTED_CREDENTIAL_IDS)
            val selectedMiniAppIds = readOptionalIdSet(prefs, CloudBackupPrefs.KEY_MINI_APP_SELECTION_CUSTOM, CloudBackupPrefs.KEY_SELECTED_MINI_APP_IDS)
            return ExportOptions(
                includeWorkflows = prefs.getBoolean(CloudBackupPrefs.KEY_INCLUDE_WORKFLOWS, true),
                includeCredentials = prefs.getBoolean(CloudBackupPrefs.KEY_INCLUDE_CREDENTIALS, true),
                includePreconditions = prefs.getBoolean(CloudBackupPrefs.KEY_INCLUDE_PRECONDITIONS, true),
                includeMiniApps = prefs.getBoolean(CloudBackupPrefs.KEY_INCLUDE_MINI_APPS, true),
                selectedWorkflowIds = selectedWorkflowIds,
                selectedCredentialIds = selectedCredentialIds,
                selectedPreconditionIds = selectedPreconditionIds,
                selectedMiniAppIds = selectedMiniAppIds,
                autoIncludeDependencies = prefs.getBoolean(CloudBackupPrefs.KEY_AUTO_INCLUDE_DEPS, true),
                includeChats = prefs.getBoolean(CloudBackupPrefs.KEY_INCLUDE_CHATS, true),
                includeMedia = prefs.getBoolean(CloudBackupPrefs.KEY_INCLUDE_MEDIA, false),
                mediaFilter =
                    MediaBackupFilter(
                        includePhotos = prefs.getBoolean(CloudBackupPrefs.KEY_INCLUDE_PHOTOS, true),
                        includeVideos = prefs.getBoolean(CloudBackupPrefs.KEY_INCLUDE_VIDEOS, false),
                        includeAudio = prefs.getBoolean(CloudBackupPrefs.KEY_INCLUDE_AUDIO, true),
                        includeDocuments = prefs.getBoolean(CloudBackupPrefs.KEY_INCLUDE_DOCS, true),
                    ),
            )
        }

        private fun readOptionalIdSet(
            prefs: android.content.SharedPreferences,
            customFlagKey: String,
            idsKey: String,
        ): Set<String>? =
            if (prefs.getBoolean(customFlagKey, false)) {
                prefs.getStringSet(idsKey, emptySet()).orEmpty().toSet()
            } else {
                null
            }

        private suspend fun executeUpload(
            prefs: android.content.SharedPreferences,
            serverUrl: String,
            sessionToken: String,
            brk: ByteArray,
            options: ExportOptions,
            isManual: Boolean,
        ): Result {
            val scratchDir = File(context.cacheDir, "cloud_backup_$id")
            var lastNotifMs = 0L
            return try {
                val engine = CloudBackupSyncEngine()
                val snapshot =
                    uploadMutex.withLock {
                        engine.uploadSnapshotIfChanged(
                            bridge = backupBridge,
                            backupService = backupService,
                            serverUrl = serverUrl,
                            sessionToken = sessionToken,
                            brk = brk,
                            options = options,
                            scratchDir = scratchDir,
                            onProgress = { uploadedBytes, totalBytes, stage ->
                                val percent =
                                    if (totalBytes > 0L) {
                                        ((uploadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                    } else {
                                        0
                                    }
                                setProgress(
                                    workDataOf(
                                        KEY_PROGRESS_UPLOADED_BYTES to uploadedBytes,
                                        KEY_PROGRESS_TOTAL_BYTES to totalBytes,
                                        KEY_PROGRESS_PERCENT to percent,
                                        KEY_PROGRESS_STAGE to stage,
                                    ),
                                )
                                val now = System.currentTimeMillis()
                                if (now - lastNotifMs >= 400L || percent == 100) {
                                    lastNotifMs = now
                                    runCatching {
                                        setForeground(
                                            createForegroundInfo(
                                                buildProgressNotification(stage, uploadedBytes, totalBytes, percent),
                                            ),
                                        )
                                    }
                                }
                            },
                        )
                    }
                if (snapshot == null) {
                    dismissBackupNotifications()
                    return Result.success(
                        workDataOf(
                            "skipped_no_changes" to true,
                            "uploaded_bytes" to 0L,
                            KEY_PROGRESS_STAGE to "No changes since last backup",
                        ),
                    )
                }
                prefs.edit()
                    .putLong(CloudBackupPrefs.KEY_LAST_BACKUP_MS, System.currentTimeMillis())
                    .putLong(CloudBackupPrefs.KEY_LAST_CHAT_BYTES, snapshot.chatBytes)
                    .putLong(CloudBackupPrefs.KEY_LAST_MEDIA_BYTES, snapshot.mediaBytes)
                    .putInt(CloudBackupPrefs.KEY_LAST_MESSAGE_COUNT, snapshot.messageCount)
                    .putInt(CloudBackupPrefs.KEY_LAST_MEDIA_COUNT, snapshot.mediaCount)
                    .putString(CloudBackupPrefs.KEY_LAST_BACKUP_TRIGGER, if (isManual) "Manual" else "Automatic")
                    .apply()
                val totalUploaded = snapshot.chatBytes + snapshot.mediaBytes
                dismissBackupNotifications()
                Result.success(
                    workDataOf(
                        "snapshot_id" to snapshot.id,
                        "messages" to snapshot.messageCount,
                        "media" to snapshot.mediaCount,
                        "uploaded_bytes" to totalUploaded,
                    ),
                )
            } catch (e: CancellationException) {
                dismissBackupNotifications()
                throw e
            } catch (e: IOException) {
                handleUploadFailure(e.message, isManual, retryable = true)
            } catch (e: GeneralSecurityException) {
                handleUploadFailure(e.message, isManual, retryable = false)
            } catch (e: SecurityException) {
                handleUploadFailure(e.message, isManual, retryable = false)
            } catch (e: IllegalStateException) {
                handleUploadFailure(e.message, isManual, retryable = false)
            } catch (e: IllegalArgumentException) {
                handleUploadFailure(e.message, isManual, retryable = false)
            } catch (e: SerializationException) {
                handleUploadFailure(e.message, isManual, retryable = false)
            } finally {
                brk.fill(0)
                scratchDir.deleteRecursively()
            }
        }

        private fun handleUploadFailure(
            rawMessage: String?,
            isManual: Boolean,
            retryable: Boolean,
        ): Result {
            Log.w(TAG, "Cloud backup failed (retryable=$retryable): $rawMessage")
            val errMsg = rawMessage ?: "Backup failed"
            return if (retryable && !isManual && runAttemptCount < 3) {
                Result.retry()
            } else {
                postStatusNotification("Cloud Backup Failed", errMsg)
                Result.failure(workDataOf(KEY_ERROR to errMsg))
            }
        }

        private fun ensureNotificationChannel() {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel =
                    NotificationChannel(
                        CHANNEL_ID,
                        "Cloud & Chat Backup",
                        NotificationManager.IMPORTANCE_LOW,
                    ).apply {
                        description = "Shows progress and completion status for encrypted cloud backups"
                    }
                nm.createNotificationChannel(channel)
            }
        }

        private fun createForegroundInfo(notification: Notification): ForegroundInfo =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ForegroundInfo(NOTIF_ID_PROGRESS, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                ForegroundInfo(NOTIF_ID_PROGRESS, notification)
            }

        private fun buildProgressNotification(
            stage: String,
            uploadedBytes: Long,
            totalBytes: Long,
            percent: Int,
        ): Notification {
            val cancelIntent = WorkManager.getInstance(context).createCancelPendingIntent(id)
            val title =
                if (totalBytes > 0L) {
                    "ZopHop Cloud Backup • $percent%"
                } else {
                    "ZopHop Cloud Backup"
                }
            val metrics =
                if (totalBytes > 0L) {
                    "${formatMegabytes(uploadedBytes)} / ${formatMegabytes(totalBytes)}"
                } else {
                    null
                }
            val detail = if (metrics != null) "$metrics • $stage" else stage
            val expanded = if (metrics != null) "$metrics\n$stage" else stage
            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(detail)
                .setStyle(NotificationCompat.BigTextStyle().bigText(expanded))
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setProgress(100, percent, totalBytes <= 0L)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelIntent)
                .build()
        }

        private fun dismissBackupNotifications() {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(NOTIF_ID_PROGRESS)
            nm.cancel(NOTIF_ID_STATUS)
        }

        private fun postStatusNotification(
            title: String,
            text: String,
        ) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val notif =
                NotificationCompat.Builder(context, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setPriority(NotificationCompat.PRIORITY_LOW)
                    .setAutoCancel(true)
                    .build()
            nm.notify(NOTIF_ID_STATUS, notif)
        }

        private fun formatMegabytes(bytes: Long): String =
            String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))

        companion object {
            private val uploadMutex = Mutex()
            private const val TAG = "CloudBackupWorker"
            const val CHANNEL_ID = "zophop_cloud_backup"
            private const val NOTIF_ID_PROGRESS = 4401
            private const val NOTIF_ID_STATUS = 4402
            const val KEY_PROGRESS_UPLOADED_BYTES = "progress_uploaded_bytes"
            const val KEY_PROGRESS_TOTAL_BYTES = "progress_total_bytes"
            const val KEY_PROGRESS_PERCENT = "progress_percent"
            const val KEY_PROGRESS_STAGE = "progress_stage"
            const val KEY_ERROR = "error"
        }
    }
