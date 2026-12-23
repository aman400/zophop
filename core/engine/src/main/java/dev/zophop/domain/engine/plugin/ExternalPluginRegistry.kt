package dev.zophop.domain.engine.plugin

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.BadParcelableException
import android.os.IBinder
import android.os.RemoteException
import android.util.Log
import dev.zophop.domain.engine.ExternalNodePluginLookup
import dev.zophop.plugin.api.INodePluginService
import dev.zophop.plugin.api.NodeExecutor
import dev.zophop.plugin.api.NodePluginManifest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

data class ExternalPluginServiceInfo(
    val packageName: String,
    val serviceClassName: String,
    val manifest: NodePluginManifest,
    val apiVersion: Int,
)

open class ExternalPluginRegistry(
    private val context: Context?,
) : ExternalNodePluginLookup {
    override fun createExternalExecutor(
        typeId: String,
        credentialRepository: dev.zophop.data.CredentialRepository?,
    ): NodeExecutor? {
        val pluginInfo = getPluginByTypeId(typeId) ?: return null
        return ExternalPluginExecutor(pluginInfo, credentialRepository)
    }

    companion object {
        const val ACTION_NODE_SERVICE = "dev.zophop.plugin.ACTION_NODE_SERVICE"
        private const val DISCOVERY_TIMEOUT_MS = 5_000L
        private const val TAG = "ExternalPluginRegistry"

        fun isNodeTypeMissingExternalPlugin(
            nodeType: String,
            availableExternalTypeIds: Set<String>?,
        ): Boolean {
            if (availableExternalTypeIds == null || nodeType.isBlank()) return false
            if (BuiltInPluginRegistry.getBuiltInManifestByTypeId(nodeType) != null) return false
            return availableExternalTypeIds.none { installedTypeId ->
                installedTypeId.equals(nodeType, ignoreCase = true) ||
                    installedTypeId.endsWith(".$nodeType", ignoreCase = true) ||
                    nodeType.endsWith(".$installedTypeId", ignoreCase = true)
            }
        }
    }

    internal var signatureVerifier: (Context, String) -> Boolean = ::hasMatchingSignature

    private val discoveredPlugins = ConcurrentHashMap<String, ExternalPluginServiceInfo>()

    open fun getPluginByTypeId(typeId: String): ExternalPluginServiceInfo? {
        val plugin =
            discoveredPlugins[typeId]
                ?: discoveredPlugins.values.find {
                    it.manifest.typeId.equals(typeId, ignoreCase = true) ||
                        it.manifest.typeId.endsWith(".$typeId", ignoreCase = true) ||
                        typeId.endsWith(".${it.manifest.typeId}", ignoreCase = true)
                }
                ?: return null
        val ctx = context ?: return plugin
        val disabledPluginsStr =
            ctx
                .getSharedPreferences("zophop_encrypted_prefs", Context.MODE_PRIVATE)
                .getString("disabled_plugin_packages", "") ?: ""
        val disabledPackages = disabledPluginsStr.split(",").map { it.trim() }.toSet()
        if (disabledPackages.contains(plugin.packageName)) return null
        return plugin
    }

    open suspend fun discoverPlugins(): List<ExternalPluginServiceInfo> =
        withContext(Dispatchers.IO) {
            val ctx = context ?: return@withContext emptyList()
            val intent = Intent(ACTION_NODE_SERVICE)
            val resolveInfos = ctx.packageManager.queryIntentServices(intent, 0)

            val disabledPluginsStr =
                ctx
                    .getSharedPreferences("zophop_encrypted_prefs", Context.MODE_PRIVATE)
                    .getString("disabled_plugin_packages", "") ?: ""
            val disabledPackages = disabledPluginsStr.split(",").map { it.trim() }.toSet()

            val newMap = ConcurrentHashMap<String, ExternalPluginServiceInfo>()
            val validServices = resolveInfos.mapNotNull { it.serviceInfo }
                .filter {
                    it.packageName != ctx.packageName &&
                        !disabledPackages.contains(it.packageName) &&
                        signatureVerifier(ctx, it.packageName)
                }

            for (serviceInfo in validServices) {
                val componentName = ComponentName(serviceInfo.packageName, serviceInfo.name)
                val serviceIntent = Intent().apply { component = componentName }
                val pluginInfoList =
                    withTimeoutOrNull(DISCOVERY_TIMEOUT_MS) {
                        queryPluginServiceList(ctx, serviceIntent, serviceInfo.packageName, serviceInfo.name)
                    } ?: emptyList()

                for (pluginInfo in pluginInfoList) {
                    newMap[pluginInfo.manifest.typeId] = pluginInfo
                }
            }

            discoveredPlugins.clear()
            discoveredPlugins.putAll(newMap)
            discoveredPlugins.values.toList()
        }

    @Suppress("DEPRECATION")
    private fun hasMatchingSignature(
        ctx: Context,
        packageName: String,
    ): Boolean =
        try {
            ctx.packageManager.checkSignatures(ctx.packageName, packageName) == PackageManager.SIGNATURE_MATCH
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }

    private suspend fun queryPluginServiceList(
        ctx: Context,
        intent: Intent,
        packageName: String,
        className: String,
    ): List<ExternalPluginServiceInfo> {
        val (service, connection) = bindForBinder(ctx, intent) ?: return emptyList()
        return try {
            val binder = INodePluginService.Stub.asInterface(service)
            val apiVersion = binder.pluginApiVersion
            val manifests = binder.manifests ?: emptyList()
            manifests.map { manifest ->
                ExternalPluginServiceInfo(packageName, className, manifest, apiVersion)
            }
        } catch (e: RemoteException) {
            Log.w(TAG, "RemoteException querying plugin '$packageName': ${e.message}")
            emptyList()
        } catch (e: SecurityException) {
            Log.w(TAG, "SecurityException querying plugin '$packageName': ${e.message}")
            emptyList()
        } catch (e: IllegalStateException) {
            Log.w(TAG, "IllegalStateException querying plugin '$packageName': ${e.message}")
            emptyList()
        } catch (e: BadParcelableException) {
            Log.w(
                TAG,
                "Skipping incompatible external plugin '$packageName': BadParcelable (${e.message})",
            )
            emptyList()
        } catch (ignored: RuntimeException) {
            Log.w(
                TAG,
                "Skipping incompatible external plugin '$packageName': " +
                    "${ignored.javaClass.simpleName} (${ignored.message})",
            )
            emptyList()
        } finally {
            safeUnbind(ctx, connection)
        }
    }

    private suspend fun bindForBinder(
        ctx: Context,
        intent: Intent,
    ): Pair<IBinder, ServiceConnection>? =
        suspendCancellableCoroutine { continuation ->
            val resumed = AtomicBoolean(false)
            lateinit var connection: ServiceConnection
            connection =
                object : ServiceConnection {
                    override fun onServiceConnected(
                        name: ComponentName?,
                        service: IBinder?,
                    ) {
                        if (resumed.compareAndSet(false, true) && continuation.isActive) {
                            if (service != null) {
                                continuation.resume(service to this)
                            } else {
                                safeUnbind(ctx, this)
                                continuation.resume(null)
                            }
                        }
                    }

                    override fun onServiceDisconnected(name: ComponentName?) {
                        if (resumed.compareAndSet(false, true) && continuation.isActive) {
                            continuation.resume(null)
                        }
                    }

                    override fun onBindingDied(name: ComponentName?) {
                        if (resumed.compareAndSet(false, true) && continuation.isActive) {
                            continuation.resume(null)
                        }
                    }

                    override fun onNullBinding(name: ComponentName?) {
                        if (resumed.compareAndSet(false, true) && continuation.isActive) {
                            safeUnbind(ctx, this)
                            continuation.resume(null)
                        }
                    }
                }

            continuation.invokeOnCancellation {
                if (resumed.compareAndSet(false, true)) {
                    safeUnbind(ctx, connection)
                }
            }

            val isBound =
                try {
                    ctx.bindService(intent, connection, Context.BIND_AUTO_CREATE)
                } catch (_: SecurityException) {
                    false
                } catch (_: IllegalArgumentException) {
                    false
                } catch (_: IllegalStateException) {
                    false
                }

            if (!isBound && resumed.compareAndSet(false, true) && continuation.isActive) {
                continuation.resume(null)
            }
        }

    private fun safeUnbind(
        ctx: Context,
        connection: ServiceConnection,
    ) {
        try {
            ctx.unbindService(connection)
        } catch (_: IllegalArgumentException) {
        } catch (_: IllegalStateException) {
        }
    }
}
