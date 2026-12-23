package dev.zophop.plugin.api

@CommonParcelize
data class CredentialSpec(
    val typeId: String,
    val displayName: String,
    val description: String = "",
    val fields: List<ConfigFieldSpec> = emptyList(),
) : PlatformParcelable
