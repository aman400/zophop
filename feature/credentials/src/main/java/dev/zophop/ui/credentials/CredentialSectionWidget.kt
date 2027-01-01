@file:Suppress("MatchingDeclarationName")

package dev.zophop.ui.credentials

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import dev.zophop.core.ui.credentials.CredentialSectionPlugin
import dev.zophop.core.ui.credentials.CredentialSectionRegistry
import dev.zophop.domain.engine.CredentialHealthChecker

/**
 * Reusable healthcheck probe plugin for supported service credential types.
 */
@Immutable
data object HealthcheckSectionPlugin : CredentialSectionPlugin {
    override val id: String = "healthcheck"
    override val priority: Int = 10

    override fun matches(
        credentialType: String,
        credentialId: String?,
    ): Boolean = CredentialHealthChecker.supportsHealthcheck(credentialType)

    @Composable
    override fun Content(
        credentialType: String,
        credentialId: String?,
        dataMap: Map<String, String>,
        onDataChanged: (Map<String, String>) -> Unit,
        modifier: Modifier,
    ) {
        CredentialHealthcheckSection(
            credentialType = credentialType,
            credentialDataMap = dataMap,
        )
    }
}

/**
 * Default reusable credential plugins provided by `:feature:credentials`.
 * Mini-app specific credential UI plugins (e.g., Immich, ZopHop Server) are registered
 * by composition roots (`:app`, `:desktopApp`) via [CredentialSectionRegistry].
 */
fun defaultFeatureCredentialPlugins(): List<CredentialSectionPlugin> =
    listOf(
        HealthcheckSectionPlugin,
    )

fun defaultFeatureCredentialRegistry(
    extraPlugins: List<CredentialSectionPlugin> = emptyList(),
): CredentialSectionRegistry = CredentialSectionRegistry(extraPlugins + defaultFeatureCredentialPlugins())
