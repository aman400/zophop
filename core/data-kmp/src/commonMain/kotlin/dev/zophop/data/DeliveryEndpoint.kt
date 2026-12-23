package dev.zophop.data

data class DeliveryEndpoint(
    val id: String = randomUuid(),
    val name: String = "Primary Server",
    val serverType: String = ServerType.NTFY,
    val serverUrl: String = "",
    val topic: String = "",
    val token: String = "",
    val isEnabled: Boolean = true,
)
