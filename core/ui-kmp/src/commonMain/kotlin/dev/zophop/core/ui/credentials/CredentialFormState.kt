package dev.zophop.core.ui.credentials

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Shared state holder for creating or editing a credential on Android and Desktop.
 */
@Stable
class CredentialFormState(
    initialName: String = "",
    initialType: String = "",
    initialDataMap: Map<String, String> = emptyMap(),
) {
    private val originalName = initialName
    private val originalType = initialType
    private val originalDataMap = initialDataMap.toMap()

    var name: String by mutableStateOf(initialName)
    var selectedType: String by mutableStateOf(initialType)
    var dataMap: Map<String, String> by mutableStateOf(initialDataMap.toMap())
        private set

    var revealedKeys: Set<String> by mutableStateOf(emptySet())
        private set

    val isDirty: Boolean
        get() = name != originalName || selectedType != originalType || dataMap != originalDataMap

    fun isValid(): Boolean = name.isNotBlank() && selectedType.isNotBlank()

    fun updateField(
        key: String,
        value: String,
    ) {
        dataMap = dataMap.toMutableMap().apply { put(key, value) }
    }

    fun replaceDataMap(next: Map<String, String>) {
        dataMap = next.toMap()
    }

    fun selectType(
        newType: String,
        preserveData: Boolean = false,
    ) {
        if (selectedType == newType) return
        selectedType = newType
        if (!preserveData) {
            dataMap = emptyMap()
            revealedKeys = emptySet()
        }
    }

    fun toggleFieldVisibility(key: String) {
        revealedKeys =
            if (key in revealedKeys) {
                revealedKeys - key
            } else {
                revealedKeys + key
            }
    }

    fun isFieldRevealed(key: String): Boolean = key in revealedKeys

    fun hideAllSecrets() {
        revealedKeys = emptySet()
    }
}
