package dev.zophop.ui.credentials

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.zophop.core.ui.credentials.CredentialSectionPlugin
import dev.zophop.core.ui.credentials.CredentialSectionRegistry
import dev.zophop.domain.engine.CredentialHealthChecker
import dev.zophop.domain.model.CredentialType
import dev.zophop.feature.credentials.BuildConfig
import dev.zophop.plugin.immich.ImmichCredentialSection

/**
 * Reusable Immich credential plugin registered in [CredentialSectionRegistry].
 */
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
 */
fun defaultFeatureCredentialPlugins(): List<CredentialSectionPlugin> =
    listOf(
        ImmichSectionPlugin,
        HealthcheckSectionPlugin,
    )

fun defaultFeatureCredentialRegistry(
    extraPlugins: List<CredentialSectionPlugin> = emptyList(),
): CredentialSectionRegistry = CredentialSectionRegistry(extraPlugins + defaultFeatureCredentialPlugins())
