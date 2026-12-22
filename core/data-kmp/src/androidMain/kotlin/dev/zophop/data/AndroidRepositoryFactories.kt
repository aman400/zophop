package dev.zophop.data

import android.content.Context

fun DefaultWorkflowInitializer(
    workflowRepository: WorkflowRepository,
    context: Context?,
): DefaultWorkflowInitializer =
    DefaultWorkflowInitializer(
        workflowRepository = workflowRepository,
        storage = context?.let { AndroidSettingsStorage(it, DefaultWorkflowInitializer.PREFS_NAME) },
    )

fun EncryptedPeerLocationPolicyRepository(context: Context): EncryptedPeerLocationPolicyRepository =
    EncryptedPeerLocationPolicyRepository(
        AndroidSettingsStorage(context, EncryptedPeerLocationPolicyRepository.PREFS_FILE_NAME),
    )

fun EncryptedSettingsRepository(context: Context): EncryptedSettingsRepository =
    EncryptedSettingsRepository(
        AndroidSettingsStorage(context, EncryptedSettingsRepository.PREFS_FILE_NAME),
    )

fun ChatRepository.Companion.fromContext(context: Context): ChatRepository =
    RoomChatRepository(AppDatabase.getInstance(context).chatDao())
