package dev.zophop.ui.credentials

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import dev.zophop.core.ui.credentials.CredentialSectionPlugin
import dev.zophop.core.ui.credentials.CredentialSectionRegistry
import dev.zophop.domain.model.CredentialType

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

/**
 * App-level credential section registry combining `:feature:credentials` reusable plugins
 * with `:app`'s ZopHop Server backup wizard plugin.
 */
object DefaultCredentialSectionRegistry {
    private val registry: CredentialSectionRegistry =
        defaultFeatureCredentialRegistry(
            extraPlugins = listOf(ZopHopServerSectionPlugin),
        )

    fun resolve(
        credentialType: String,
        credentialId: String?,
    ): CredentialSectionPlugin? = registry.resolvePrimary(credentialType, credentialId)
}
