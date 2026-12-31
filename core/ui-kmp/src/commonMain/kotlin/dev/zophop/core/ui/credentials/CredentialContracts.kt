package dev.zophop.core.ui.credentials

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/**
 * Result snapshot for a credential connection / healthcheck probe.
 */
@Immutable
data class CredentialHealthcheckState(
    val isRunning: Boolean = false,
    val ok: Boolean? = null,
    val summary: String = "",
    val logs: List<String> = emptyList(),
    val latencyMs: Long = 0L,
)

/**
 * Platform/engine adapter allowing credential UI plugins to run probes without depending
 * on `:core:engine-kmp` directly.
 */
@Stable
interface CredentialHealthcheckHost {
    fun supports(credentialType: String): Boolean

    suspend fun runProbe(
        credentialType: String,
        dataMap: Map<String, String>,
        onLog: (String) -> Unit = {},
    ): CredentialHealthcheckState
}

/**
 * Security lock adapter for revealing sensitive credential fields.
 */
@Stable
interface CredentialSecurityHost {
    val isLockEnabled: Boolean

    fun requestUnlock(
        title: String,
        subtitle: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit,
    )
}

@Immutable
data class CredentialEditorStyle(
    val isDark: Boolean,
    val allowDebugHttp: Boolean = false,
    val showTerminalButton: Boolean = true,
)

/**
 * Modular UI plugin for a credential type's custom editor or diagnostic section.
 */
@Stable
interface CredentialSectionPlugin {
    val id: String
    val priority: Int get() = 0

    fun matches(
        credentialType: String,
        credentialId: String?,
    ): Boolean

    @Composable
    fun Content(
        credentialType: String,
        credentialId: String?,
        dataMap: Map<String, String>,
        onDataChanged: (Map<String, String>) -> Unit,
        modifier: Modifier = Modifier,
    )
}

/**
 * Priority-ordered registry resolving credential section plugins.
 */
@Stable
class CredentialSectionRegistry(
    plugins: List<CredentialSectionPlugin>,
) {
    private val ordered: List<CredentialSectionPlugin> = plugins.sortedByDescending { it.priority }

    fun resolveAll(
        credentialType: String,
        credentialId: String?,
    ): List<CredentialSectionPlugin> = ordered.filter { it.matches(credentialType, credentialId) }

    fun resolvePrimary(
        credentialType: String,
        credentialId: String?,
    ): CredentialSectionPlugin? = resolveAll(credentialType, credentialId).firstOrNull()
}

private object NoOpCredentialHealthcheckHost : CredentialHealthcheckHost {
    override fun supports(credentialType: String): Boolean = false

    override suspend fun runProbe(
        credentialType: String,
        dataMap: Map<String, String>,
        onLog: (String) -> Unit,
    ): CredentialHealthcheckState = CredentialHealthcheckState(ok = false, summary = "Healthcheck unavailable")
}

private object NoOpCredentialSecurityHost : CredentialSecurityHost {
    override val isLockEnabled: Boolean = false

    override fun requestUnlock(
        title: String,
        subtitle: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit,
    ) = onSuccess()
}

val LocalCredentialHealthcheckHost = staticCompositionLocalOf<CredentialHealthcheckHost> { NoOpCredentialHealthcheckHost }
val LocalCredentialSecurityHost = staticCompositionLocalOf<CredentialSecurityHost> { NoOpCredentialSecurityHost }
val LocalCredentialEditorStyle = compositionLocalOf { CredentialEditorStyle(isDark = false) }
