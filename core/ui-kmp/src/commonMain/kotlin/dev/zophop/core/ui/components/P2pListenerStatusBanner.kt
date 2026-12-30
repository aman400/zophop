package dev.zophop.core.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PortableWifiOff
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

enum class P2pListenerBannerState {
    ACTIVE,
    TEMPORARY_PAIRING,
    DISABLED,
    PORT_CONFLICT,
    ERROR,
}

@Immutable
data class P2pListenerBannerModel(
    val state: P2pListenerBannerState = P2pListenerBannerState.DISABLED,
    val port: Int = 0,
    val errorMessage: String = "",
    val relayConnected: Boolean = false,
    val isAdvertising: Boolean = false,
    val advertisingError: String = "",
    val suggestedFreePort: Int? = null,
    val isBusy: Boolean = false,
)

/**
 * Unified, intuitive status indicator for P2P listener health, port conflicts,
 * temporary pairing mode, and LAN mDNS visibility.
 */
@Composable
fun P2pListenerStatusBanner(
    model: P2pListenerBannerModel,
    modifier: Modifier = Modifier,
    hideWhenHealthy: Boolean = false,
    isScanOnlyContext: Boolean = false,
    onEnable: (() -> Unit)? = null,
    onUseFreePort: ((Int) -> Unit)? = null,
    onRetry: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
) {
    val isHealthy = model.state == P2pListenerBannerState.ACTIVE && model.advertisingError.isBlank()
    AnimatedVisibility(
        visible = !(hideWhenHealthy && isHealthy),
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
        modifier = modifier,
    ) {
        val visuals = resolveBannerVisuals(model, isScanOnlyContext)
        Surface(
            color = visuals.containerColor,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier =
                        Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(visuals.accentColor.copy(alpha = 0.14f)),
                ) {
                    Icon(
                        imageVector = visuals.icon,
                        contentDescription = null,
                        tint = visuals.accentColor,
                        modifier = Modifier.size(16.dp),
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Text(
                        text = visuals.title,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = visuals.contentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (visuals.subtitle.isNotBlank()) {
                        Text(
                            text = visuals.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = visuals.contentColor.copy(alpha = 0.85f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                BannerActionButton(
                    model = model,
                    contentColor = visuals.accentColor,
                    onEnable = onEnable,
                    onUseFreePort = onUseFreePort,
                    onRetry = onRetry,
                    onOpenSettings = onOpenSettings,
                )
            }
        }
    }
}

@Composable
private fun BannerActionButton(
    model: P2pListenerBannerModel,
    contentColor: Color,
    onEnable: (() -> Unit)?,
    onUseFreePort: ((Int) -> Unit)?,
    onRetry: (() -> Unit)?,
    onOpenSettings: (() -> Unit)?,
) {
    val action: Pair<String, () -> Unit>? =
        when (model.state) {
            P2pListenerBannerState.DISABLED ->
                when {
                    onEnable != null -> "Enable" to onEnable
                    onOpenSettings != null -> "Settings" to onOpenSettings
                    else -> null
                }
            P2pListenerBannerState.PORT_CONFLICT -> {
                val suggested = model.suggestedFreePort
                when {
                    suggested != null && onUseFreePort != null -> "Use :$suggested" to { onUseFreePort(suggested) }
                    onOpenSettings != null -> "Fix Port" to onOpenSettings
                    onRetry != null -> "Retry" to onRetry
                    else -> null
                }
            }
            P2pListenerBannerState.ERROR ->
                when {
                    onRetry != null -> "Retry" to onRetry
                    onOpenSettings != null -> "Settings" to onOpenSettings
                    else -> null
                }
            P2pListenerBannerState.ACTIVE,
            P2pListenerBannerState.TEMPORARY_PAIRING,
            ->
                if (model.advertisingError.isNotBlank() && onRetry != null) {
                    "Retry" to onRetry
                } else {
                    null
                }
        }

    if (action != null) {
        TextButton(
            onClick = action.second,
            enabled = !model.isBusy,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            colors = ButtonDefaults.textButtonColors(contentColor = contentColor),
        ) {
            if (model.isBusy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(13.dp),
                    strokeWidth = 1.8.dp,
                    color = contentColor,
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
            Text(
                text = action.first,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}

private data class BannerVisuals(
    val containerColor: Color,
    val contentColor: Color,
    val accentColor: Color,
    val icon: ImageVector,
    val title: String,
    val subtitle: String,
)

@Composable
private fun resolveBannerVisuals(
    model: P2pListenerBannerModel,
    isScanOnlyContext: Boolean,
): BannerVisuals {
    val cs = MaterialTheme.colorScheme
    return when (model.state) {
        P2pListenerBannerState.ACTIVE -> {
            val hasBroadcastIssue = model.advertisingError.isNotBlank()
            if (hasBroadcastIssue) {
                BannerVisuals(
                    containerColor = cs.secondaryContainer.copy(alpha = 0.7f),
                    contentColor = cs.onSecondaryContainer,
                    accentColor = cs.secondary,
                    icon = Icons.Default.ErrorOutline,
                    title = "Listening on :${model.port}",
                    subtitle = model.advertisingError,
                )
            } else {
                val lanLabel = if (model.isAdvertising) "Visible on local Wi-Fi" else "Starting LAN broadcast..."
                BannerVisuals(
                    containerColor = cs.primaryContainer.copy(alpha = 0.45f),
                    contentColor = cs.onPrimaryContainer,
                    accentColor = cs.primary,
                    icon = Icons.Default.VerifiedUser,
                    title = "P2P listener active • :${model.port}",
                    subtitle = lanLabel,
                )
            }
        }
        P2pListenerBannerState.TEMPORARY_PAIRING ->
            BannerVisuals(
                containerColor = cs.primaryContainer.copy(alpha = 0.55f),
                contentColor = cs.onPrimaryContainer,
                accentColor = cs.primary,
                icon = Icons.Default.Radar,
                title = "Temporary pairing listener • :${model.port}",
                subtitle = "Active while pairing • Stops when closed (P2P is disabled in settings)",
            )
        P2pListenerBannerState.DISABLED -> {
            val subtitle =
                when {
                    isScanOnlyContext -> "Hidden on LAN • You can still scan QR or browse nearby devices"
                    model.relayConnected -> "Using relay fallback • Direct P2P & LAN broadcast are off"
                    else -> "Direct messages & LAN broadcast are off"
                }
            BannerVisuals(
                containerColor = cs.surfaceContainerHigh,
                contentColor = cs.onSurface,
                accentColor = cs.onSurfaceVariant,
                icon = Icons.Default.PortableWifiOff,
                title = "P2P listener disabled",
                subtitle = subtitle,
            )
        }
        P2pListenerBannerState.PORT_CONFLICT -> {
            val fallbackNote = if (model.relayConnected) " • Using relay fallback" else ""
            BannerVisuals(
                containerColor = cs.errorContainer,
                contentColor = cs.onErrorContainer,
                accentColor = cs.error,
                icon = Icons.Default.ErrorOutline,
                title = "Port ${model.port} is already in use",
                subtitle = "Direct P2P & LAN broadcast stopped$fallbackNote",
            )
        }
        P2pListenerBannerState.ERROR -> {
            val fallbackNote = if (model.relayConnected) " (using relay fallback)" else ""
            BannerVisuals(
                containerColor = cs.errorContainer,
                contentColor = cs.onErrorContainer,
                accentColor = cs.error,
                icon = Icons.Default.ErrorOutline,
                title = "P2P listener error$fallbackNote",
                subtitle = model.errorMessage.ifBlank { "Unable to listen on port ${model.port}" },
            )
        }
    }
}
