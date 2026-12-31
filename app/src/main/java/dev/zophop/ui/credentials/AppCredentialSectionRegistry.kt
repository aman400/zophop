package dev.zophop.ui.credentials

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.zophop.BuildConfig
import dev.zophop.core.ui.credentials.CredentialSectionPlugin
import dev.zophop.core.ui.credentials.CredentialSectionRegistry
import dev.zophop.domain.model.CredentialType
import dev.zophop.plugin.immich.ImmichCredentialSection

@Immutable
data object ZopHopServerSectionPlugin : CredentialSectionPlugin {
    override val id: String = "zophop_server"
    override val priority: Int = 100

    override fun matches(
        credentialType: String,
        credentialId: String?,
    ): Boolean = credentialType.equals(CredentialType.BLOB_AUTH, ignoreCase = true)

    @Composable
    override fun Content(
        credentialType: String,
        credentialId: String?,
        dataMap: Map<String, String>,
        onDataChanged: (Map<String, String>) -> Unit,
        modifier: Modifier,
    ) {
        ZopHopServerCredentialSection(
            credentialId = credentialId,
            credentialDataMap = dataMap,
            onDataChanged = onDataChanged,
        )
    }
}

@Immutable
data object ImmichSectionPlugin : CredentialSectionPlugin {
    override val id: String = "immich_auth"
    override val priority: Int = 90

    override fun matches(
        credentialType: String,
        credentialId: String?,
    ): Boolean = credentialType.equals(CredentialType.IMMICH_AUTH, ignoreCase = true)

    @Composable
    override fun Content(
        credentialType: String,
        credentialId: String?,
        dataMap: Map<String, String>,
        onDataChanged: (Map<String, String>) -> Unit,
        modifier: Modifier,
    ) {
        var showImmichTerminal by remember { mutableStateOf(false) }
        ImmichCredentialSection(
            credentialDataMap = dataMap,
            allowDebugHttp = BuildConfig.DEBUG,
            onTestWithTerminal = { _, _ -> showImmichTerminal = true },
        )
        if (showImmichTerminal) {
            CredentialHealthcheckTerminalSheet(
                credentialType = credentialType,
                credentialDataMap = dataMap,
                onDismiss = { showImmichTerminal = false },
            )
        }
    }
}

/**
 * App-level credential section registry combining `:feature:credentials` reusable plugins
 * with `:app`'s ZopHop Server backup wizard plugin and bundled mini-app plugins (Immich).
 */
object DefaultCredentialSectionRegistry {
    private val registry: CredentialSectionRegistry =
        defaultFeatureCredentialRegistry(
            extraPlugins =
                listOf(
                    ZopHopServerSectionPlugin,
                    ImmichSectionPlugin,
                ),
        )

    fun resolve(
        credentialType: String,
        credentialId: String?,
    ): CredentialSectionPlugin? = registry.resolvePrimary(credentialType, credentialId)
}
