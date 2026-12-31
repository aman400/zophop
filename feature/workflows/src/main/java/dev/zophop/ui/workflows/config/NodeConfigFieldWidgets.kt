package dev.zophop.ui.workflows.config

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.zophop.core.ui.components.HeaderInputEditor
import dev.zophop.core.ui.components.InfoTooltipField
import dev.zophop.core.ui.components.QueryParamsInputEditor
import dev.zophop.core.ui.components.SearchableDropdownSelector
import dev.zophop.domain.model.Credential
import dev.zophop.plugin.api.ConfigFieldSpec
import dev.zophop.ui.workflows.AutocompleteTextField
import dev.zophop.ui.workflows.SingleAppDropdownSelector
import dev.zophop.ui.workflows.TargetAppMultiSelectPicker

@Immutable
data class PackageFilterFieldWidget(
    override val field: ConfigFieldSpec,
) : NodeConfigFieldWidget {
    @Composable
    override fun Content(
        currentValue: String,
        onValueChange: (String) -> Unit,
        modifier: Modifier,
    ) {
        TargetAppMultiSelectPicker(
            selectedPackagesString = currentValue,
            onPackagesChanged = onValueChange,
        )
    }
}

@Immutable
data class TestPackageNameFieldWidget(
    override val field: ConfigFieldSpec,
) : NodeConfigFieldWidget {
    @Composable
    override fun Content(
        currentValue: String,
        onValueChange: (String) -> Unit,
        modifier: Modifier,
    ) {
        SingleAppDropdownSelector(
            selectedPackage = currentValue,
            onPackageSelected = onValueChange,
        )
    }
}

@Immutable
data class CompanionDeviceFieldWidget(
    override val field: ConfigFieldSpec,
) : NodeConfigFieldWidget {
    @Composable
    override fun Content(
        currentValue: String,
        onValueChange: (String) -> Unit,
        modifier: Modifier,
    ) {
        val host = LocalNodeConfigHost.current
        CompanionDeviceDropdownSelector(
            selectedPeerId = currentValue,
            companionDevices = host.companionDevices,
            onPeerSelected = onValueChange,
            tooltip = field.tooltip ?: field.label,
        )
    }
}

@Immutable
data class TextFieldConfigWidget(
    override val field: ConfigFieldSpec.TextField,
) : NodeConfigFieldWidget {
    @Composable
    override fun Content(
        currentValue: String,
        onValueChange: (String) -> Unit,
        modifier: Modifier,
    ) {
        val host = LocalNodeConfigHost.current
        RenderTextFieldConfig(
            field = field,
            currentVal = currentValue,
            onValueChange = onValueChange,
            availableVariables = host.availableVariables,
            selectedCredential = host.selectedCredential,
            isLockEnabled = host.isLockEnabled,
        )
    }
}

@Immutable
data class DropdownFieldConfigWidget(
    override val field: ConfigFieldSpec.DropdownField,
) : NodeConfigFieldWidget {
    @Composable
    override fun Content(
        currentValue: String,
        onValueChange: (String) -> Unit,
        modifier: Modifier,
    ) {
        RenderDropdownConfig(
            field = field,
            currentVal = currentValue,
            onValueChange = onValueChange,
        )
    }
}

@Immutable
data class CodeTemplateFieldConfigWidget(
    override val field: ConfigFieldSpec.CodeTemplateField,
) : NodeConfigFieldWidget {
    @Composable
    override fun Content(
        currentValue: String,
        onValueChange: (String) -> Unit,
        modifier: Modifier,
    ) {
        val host = LocalNodeConfigHost.current
        RenderCodeTemplateConfig(
            field = field,
            currentVal = currentValue,
            onValueChange = onValueChange,
            availableVariables = host.availableVariables,
            selectedCredential = host.selectedCredential,
            isLockEnabled = host.isLockEnabled,
        )
    }
}

object DefaultNodeConfigFieldRegistry {
    val default: NodeConfigFieldRegistry =
        NodeConfigFieldRegistry(
            factories =
                listOf(
                    NodeConfigFieldFactory { field ->
                        when (field.key) {
                            "packageFilter" -> PackageFilterFieldWidget(field)
                            "testPackageName" -> TestPackageNameFieldWidget(field)
                            "targetPeerId" -> CompanionDeviceFieldWidget(field)
                            else -> null
                        }
                    },
                    NodeConfigFieldFactory { field ->
                        when (field) {
                            is ConfigFieldSpec.TextField -> TextFieldConfigWidget(field)
                            is ConfigFieldSpec.DropdownField -> DropdownFieldConfigWidget(field)
                            is ConfigFieldSpec.CodeTemplateField -> CodeTemplateFieldConfigWidget(field)
                        }
                    },
                ),
            fallbackFactory =
                NodeConfigFieldFactory { field ->
                    when (field) {
                        is ConfigFieldSpec.TextField -> TextFieldConfigWidget(field)
                        is ConfigFieldSpec.DropdownField -> DropdownFieldConfigWidget(field)
                        is ConfigFieldSpec.CodeTemplateField -> CodeTemplateFieldConfigWidget(field)
                    }
                },
        )
}

@Composable
private fun CompanionDeviceDropdownSelector(
    selectedPeerId: String,
    companionDevices: List<Pair<String, String>>,
    onPeerSelected: (String) -> Unit,
    tooltip: String,
) {
    val effectiveVal = selectedPeerId.ifBlank { "ALL" }
    LaunchedEffect(selectedPeerId) {
        if (selectedPeerId.isBlank()) {
            onPeerSelected("ALL")
        }
    }
    val options =
        remember(companionDevices, effectiveVal) {
            buildList {
                add("ALL" to "All Linked Companions")
                companionDevices.forEach { (peerId, deviceName) ->
                    val label =
                        if (deviceName.isNotBlank()) {
                            "$deviceName (${peerId.take(8)}…)"
                        } else {
                            peerId
                        }
                    add(peerId to label)
                }
                if (!effectiveVal.equals("ALL", ignoreCase = true) &&
                    companionDevices.none { it.first.equals(effectiveVal, ignoreCase = true) }
                ) {
                    add(effectiveVal to "Saved Companion (${effectiveVal.take(12)}…)")
                }
            }
        }
    val selectedLabel = options.find { it.first.equals(effectiveVal, ignoreCase = true) }?.second ?: effectiveVal
    SearchableDropdownSelector(
        selectedItemText = selectedLabel,
        label = "Target Companion Device",
        searchPlaceholder = "Filter companion devices...",
        items = options,
        itemText = { it.second },
        onItemSelected = { option ->
            if (option != null) {
                onPeerSelected(option.first)
            }
        },
        isItemSelected = { option -> option.first.equals(effectiveVal, ignoreCase = true) },
        showNoneOption = false,
        tooltipText = tooltip,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun RenderTextFieldConfig(
    field: ConfigFieldSpec.TextField,
    currentVal: String,
    onValueChange: (String) -> Unit,
    availableVariables: List<String>,
    selectedCredential: Credential?,
    isLockEnabled: Boolean = false,
) {
    val isVariableField =
        (field.key.equals("variable", ignoreCase = true) ||
            field.key.equals("inputVariable", ignoreCase = true) ||
            field.key.endsWith("Variable", ignoreCase = true)) &&
            availableVariables.isNotEmpty()

    val isTokenField =
        field.isSecret ||
            field.key.equals("token", ignoreCase = true) ||
            field.key.equals("appToken", ignoreCase = true) ||
            field.key.equals("botToken", ignoreCase = true) ||
            field.key.equals("password", ignoreCase = true)

    val placeholder = computeEffectivePlaceholder(field, currentVal, selectedCredential, isTokenField)

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        AutocompleteTextField(
            value = currentVal,
            onValueChange = onValueChange,
            label = field.label,
            tooltipText = field.tooltip ?: field.label,
            placeholder = placeholder,
            modifier = Modifier.fillMaxWidth(),
            singleLine = field.singleLine,
            minLines = field.minLines,
            availableVariables = availableVariables,
            insertRawVariable = isVariableField,
            isSecret = isTokenField,
            isLockEnabled = isLockEnabled,
        )

        if (isTokenField && selectedCredential != null) {
            val credToken =
                selectedCredential.dataMap[field.key].takeUnless { it.isNullOrBlank() }
                    ?: selectedCredential.dataMap["token"].takeUnless { it.isNullOrBlank() }
                    ?: selectedCredential.dataMap["appToken"].takeUnless { it.isNullOrBlank() }
                    ?: selectedCredential.dataMap["botToken"].takeUnless { it.isNullOrBlank() }

            if (!credToken.isNullOrBlank()) {
                val helperMsg =
                    if (currentVal.isBlank()) {
                        "🔒 Token will be used from credential: ${selectedCredential.name}. Enter value above only to override."
                    } else {
                        "✏️ Custom token override active (leave blank to use credential default)."
                    }
                Text(
                    text = helperMsg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    modifier = Modifier.padding(start = 4.dp, top = 2.dp),
                )
            }
        }
    }
}

private fun computeEffectivePlaceholder(
    field: ConfigFieldSpec.TextField,
    currentVal: String,
    selectedCredential: Credential?,
    isTokenField: Boolean,
): String? {
    if (currentVal.isNotBlank() || selectedCredential == null || !isTokenField) {
        return field.placeholder
    }
    val credToken =
        selectedCredential.dataMap[field.key].takeUnless { it.isNullOrBlank() }
            ?: selectedCredential.dataMap["token"].takeUnless { it.isNullOrBlank() }
            ?: selectedCredential.dataMap["appToken"].takeUnless { it.isNullOrBlank() }
            ?: selectedCredential.dataMap["botToken"].takeUnless { it.isNullOrBlank() }

    return if (!credToken.isNullOrBlank()) {
        if (selectedCredential.name.isNotBlank()) {
            "Token will be used from credential (${selectedCredential.name})"
        } else {
            "Token will be used from credential"
        }
    } else {
        field.placeholder
    }
}

@Composable
private fun RenderDropdownConfig(
    field: ConfigFieldSpec.DropdownField,
    currentVal: String,
    onValueChange: (String) -> Unit,
) {
    val effectiveVal = currentVal.ifBlank { field.options.firstOrNull()?.first ?: "" }
    LaunchedEffect(field.key, currentVal) {
        if (currentVal.isBlank() && effectiveVal.isNotBlank()) {
            onValueChange(effectiveVal)
        }
    }
    val selectedLabel = field.options.find { it.first == effectiveVal }?.second ?: effectiveVal
    SearchableDropdownSelector(
        selectedItemText = selectedLabel,
        label = field.label,
        searchPlaceholder = "Filter ${field.label}...",
        items = field.options,
        itemText = { it.second },
        onItemSelected = { option ->
            if (option != null) {
                onValueChange(option.first)
            }
        },
        isItemSelected = { option -> option.first == effectiveVal },
        showNoneOption = false,
        tooltipText = field.tooltip ?: field.label,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun RenderCodeTemplateConfig(
    field: ConfigFieldSpec.CodeTemplateField,
    currentVal: String,
    onValueChange: (String) -> Unit,
    availableVariables: List<String>,
    selectedCredential: Credential? = null,
    isLockEnabled: Boolean = false,
) {
    if (field.key.contains("headers", ignoreCase = true)) {
        HeaderInputEditor(
            headersString = currentVal,
            onHeadersChanged = onValueChange,
            availableVariables = availableVariables,
            attachedCredential = selectedCredential,
            isLockEnabled = isLockEnabled,
        )
    } else if (field.key.contains("queryParam", ignoreCase = true) || field.key.equals("params", ignoreCase = true)) {
        QueryParamsInputEditor(
            queryParamsString = currentVal,
            onQueryParamsChanged = onValueChange,
            availableVariables = availableVariables,
            isLockEnabled = isLockEnabled,
        )
    } else if (field.isTestField || field.key.startsWith("test", ignoreCase = true)) {
        InfoTooltipField(
            value = currentVal,
            onValueChange = onValueChange,
            label = field.label,
            tooltipText = field.tooltip ?: field.label,
            modifier = Modifier.fillMaxWidth(),
            singleLine = false,
            minLines = field.minLines,
        )
    } else {
        AutocompleteTextField(
            value = currentVal,
            onValueChange = onValueChange,
            label = field.label,
            tooltipText = field.tooltip ?: field.label,
            modifier = Modifier.fillMaxWidth(),
            minLines = field.minLines,
            singleLine = field.singleLine,
            maxLength = field.maxLength,
            availableVariables = availableVariables,
            insertRawVariable = false,
            isLockEnabled = isLockEnabled,
        )
    }
}
