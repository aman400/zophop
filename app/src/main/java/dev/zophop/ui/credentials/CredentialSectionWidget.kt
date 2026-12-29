package dev.zophop.ui.credentials

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.zophop.BuildConfig
import dev.zophop.domain.engine.CredentialHealthChecker
import dev.zophop.domain.model.CredentialType
import dev.zophop.plugin.immich.ImmichCredentialSection

/**
 * Self-contained widget for type-specific credential form sections inside [CredentialBottomSheet].
 */
@Stable
interface CredentialSectionWidget {
    val credentialType: String

    @Composable
    fun Content(
        dataMap: Map<String, String>,
        onDataChanged: (Map<String, String>) -> Unit,
    )
}

fun interface CredentialSectionFactory {
    fun create(
        credentialType: String,
        credentialId: String?,
    ): CredentialSectionWidget?
}

@Immutable
data class ZopHopServerSectionWidget(
    override val credentialType: String,
    val credentialId: String?,
) : CredentialSectionWidget {
    @Composable
    override fun Content(
        dataMap: Map<String, String>,
        onDataChanged: (Map<String, String>) -> Unit,
    ) {
        ZopHopServerCredentialSection(
            credentialId = credentialId,
            credentialDataMap = dataMap,
            onDataChanged = onDataChanged,
        )
    }
}

@Immutable
data class ImmichSectionWidget(
    override val credentialType: String,
) : CredentialSectionWidget {
    @Composable
    override fun Content(
        dataMap: Map<String, String>,
        onDataChanged: (Map<String, String>) -> Unit,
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

@Immutable
data class HealthcheckSectionWidget(
    override val credentialType: String,
) : CredentialSectionWidget {
    @Composable
    override fun Content(
        dataMap: Map<String, String>,
        onDataChanged: (Map<String, String>) -> Unit,
    ) {
        CredentialHealthcheckSection(
            credentialType = credentialType,
            credentialDataMap = dataMap,
        )
    }
}

object DefaultCredentialSectionRegistry {
    private val factories: List<CredentialSectionFactory> =
        listOf(
            CredentialSectionFactory { type, credId ->
                if (type.equals(CredentialType.BLOB_AUTH, ignoreCase = true)) {
                    ZopHopServerSectionWidget(type, credId)
                } else {
                    null
                }
            },
            CredentialSectionFactory { type, _ ->
                if (type.equals(CredentialType.IMMICH_AUTH, ignoreCase = true)) {
                    ImmichSectionWidget(type)
                } else {
                    null
                }
            },
            CredentialSectionFactory { type, _ ->
                if (CredentialHealthChecker.supportsHealthcheck(type)) {
                    HealthcheckSectionWidget(type)
                } else {
                    null
                }
            },
        )

    fun resolve(
        credentialType: String,
        credentialId: String?,
    ): CredentialSectionWidget? {
        for (factory in factories) {
            factory.create(credentialType, credentialId)?.let { return it }
        }
        return null
    }
}
