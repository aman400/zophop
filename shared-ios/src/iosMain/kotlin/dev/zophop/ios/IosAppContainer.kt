package dev.zophop.ios

import dev.zophop.data.AppDatabase
import dev.zophop.data.ChatRepository
import dev.zophop.data.CredentialRepository
import dev.zophop.data.EncryptedSettingsRepository
import dev.zophop.data.IosSettingsStorage
import dev.zophop.data.PreconditionRepository
import dev.zophop.data.RoomChatRepository
import dev.zophop.data.RoomCredentialRepository
import dev.zophop.data.RoomPreconditionRepository
import dev.zophop.data.RoomWorkflowRepository
import dev.zophop.data.WorkflowRepository
import dev.zophop.data.createIosAppDatabase
import dev.zophop.plugin.p2p.P2pIdentity
import dev.zophop.plugin.p2p.P2pIdentityStore
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL
import platform.Foundation.NSUserDomainMask

class IosAppContainer {
    val settingsStorage = IosSettingsStorage()
    val settingsRepository = EncryptedSettingsRepository(settingsStorage)
    val database: AppDatabase = createIosAppDatabase(defaultDbPath())
    val credentialRepository: CredentialRepository = RoomCredentialRepository(database.credentialDao())
    val workflowRepository: WorkflowRepository = RoomWorkflowRepository(database.workflowDao())
    val preconditionRepository: PreconditionRepository = RoomPreconditionRepository(database.preconditionDao())
    val chatRepository: ChatRepository = RoomChatRepository(database.chatDao())

    suspend fun ensureLocalIdentity(): P2pIdentity =
        P2pIdentityStore.ensureLocalIdentity(credentialRepository)

    fun close() {
        database.close()
    }

    private fun defaultDbPath(): String {
        val urls =
            NSFileManager.defaultManager.URLsForDirectory(
                directory = NSDocumentDirectory,
                inDomains = NSUserDomainMask,
            )
        val docUrl = urls.firstOrNull() as? NSURL
        val dir = docUrl?.path ?: "."
        return "$dir/zophop_db.sqlite"
    }
}
