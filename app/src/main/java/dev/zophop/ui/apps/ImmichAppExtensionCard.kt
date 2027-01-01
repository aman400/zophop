@file:Suppress("MatchingDeclarationName")

package dev.zophop.ui.apps

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.domain.model.Credential
import dev.zophop.plugin.api.miniapp.MiniAppPlugin
import dev.zophop.plugin.immich.ImmichAssetItem
import dev.zophop.plugin.immich.ImmichAssetPickerSheet
import dev.zophop.plugin.immich.ImmichBrandIcon
import dev.zophop.plugin.immich.ImmichClient
import dev.zophop.plugin.immich.ImmichConnectionConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

private const val PREVIEW_ASSET_COUNT = 6
private const val PREVIEW_COLUMNS = 3

private data class ImmichPreviewEntry(
    val asset: ImmichAssetItem,
    val thumbnail: ImageBitmap?,
)

@Suppress("LongParameterList")
@Composable
internal fun ImmichAppExtensionCard(
    plugin: MiniAppPlugin,
    isEnabled: Boolean,
    onToggleEnabled: (Boolean) -> Unit,
    immichCredentials: List<Credential>,
    selectedCredentialId: String,
    autoSaveImages: Boolean,
    autoSaveVideos: Boolean,
    wifiOnly: Boolean,
    onSelectCredentialId: (String) -> Unit,
    onToggleAutoSaveImages: (Boolean) -> Unit,
    onToggleAutoSaveVideos: (Boolean) -> Unit,
    onToggleWifiOnly: (Boolean) -> Unit,
    onOpenCredentials: () -> Unit,
) {
    val context = LocalContext.current
    var showCredMenu by remember { mutableStateOf(false) }
    var showGalleryPreview by remember { mutableStateOf(false) }
    var showDesktopPermissions by remember { mutableStateOf(false) }

    val selectedCred =
        remember(immichCredentials, selectedCredentialId) {
            immichCredentials.firstOrNull { it.id == selectedCredentialId }
                ?: immichCredentials.firstOrNull()
        }
    val activeConfig =
        remember(immichCredentials, selectedCredentialId) {
            ImmichClient.resolveConfig(
                credentials = immichCredentials,
                preferredCredentialId = selectedCredentialId,
            )
        }
    val hasImmich = selectedCred != null
    val effectiveEnabled = isEnabled && hasImmich
    val serverUrl = selectedCred?.dataMap?.get("serverUrl")?.trim().orEmpty()

    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag("apps_immich_card"),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header row
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        ImmichBrandIcon(size = 24.dp)
                    }
                }
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = plugin.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text =
                            if (hasImmich) {
                                "Connected • $serverUrl"
                            } else {
                                "Add an Immich server in Vault to connect"
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Switch(
                    checked = effectiveEnabled,
                    onCheckedChange = onToggleEnabled,
                    enabled = hasImmich,
                )
            }

            // Credential picker row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (immichCredentials.isNotEmpty()) {
                    Box(modifier = Modifier.weight(1f)) {
                        OutlinedButton(
                            onClick = { showCredMenu = true },
                            modifier = Modifier.fillMaxWidth().testTag("apps_immich_credential_picker"),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Key,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text =
                                    selectedCred?.let { cred ->
                                        val url = cred.dataMap["serverUrl"].orEmpty().trim()
                                        if (url.isNotBlank()) "${cred.name} ($url)" else cred.name
                                    } ?: "Select Immich Server",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                            )
                            Icon(imageVector = Icons.Default.ArrowDropDown, contentDescription = null)
                        }
                        DropdownMenu(
                            expanded = showCredMenu,
                            onDismissRequest = { showCredMenu = false },
                        ) {
                            immichCredentials.forEach { cred ->
                                val url = cred.dataMap["serverUrl"].orEmpty().trim()
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(cred.name, fontWeight = FontWeight.Medium)
                                            if (url.isNotBlank()) {
                                                Text(
                                                    url,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    },
                                    onClick = {
                                        showCredMenu = false
                                        onSelectCredentialId(cred.id)
                                    },
                                )
                            }
                        }
                    }
                }
                TextButton(onClick = onOpenCredentials) {
                    Text(if (immichCredentials.isEmpty()) "Configure" else "Vault")
                }
            }

            // Live library preview window
            if (effectiveEnabled && activeConfig != null) {
                ImmichLibraryPreviewWindow(
                    config = activeConfig,
                    onOpenFullGallery = { showGalleryPreview = true },
                )
            }

            if (hasImmich) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                // Auto-save settings moved from ChatSettingsScreen
                ImmichToggleRow(
                    title = "Auto-save incoming photos",
                    subtitle = "Batches and deduplicates received photos to Immich",
                    checked = autoSaveImages,
                    enabled = true,
                    testTag = "immich_auto_save_images_switch",
                    onCheckedChange = onToggleAutoSaveImages,
                )
                ImmichToggleRow(
                    title = "Auto-save incoming videos",
                    subtitle = "Batches and deduplicates received videos to Immich",
                    checked = autoSaveVideos,
                    enabled = true,
                    testTag = "immich_auto_save_videos_switch",
                    onCheckedChange = onToggleAutoSaveVideos,
                )
                if (autoSaveImages || autoSaveVideos) {
                    ImmichToggleRow(
                        title = "Wi-Fi only",
                        subtitle = "Wait for unmetered Wi-Fi before uploading",
                        checked = wifiOnly,
                        enabled = true,
                        testTag = "immich_auto_save_wifi_only_switch",
                        onCheckedChange = onToggleWifiOnly,
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            TextButton(
                onClick = { showDesktopPermissions = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Default.Computer,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Desktop Companion Permissions")
            }
        }
    }

    if (showDesktopPermissions) {
        dev.zophop.ui.p2p.MiniAppCompanionPermissionsSheet(
            appId = dev.zophop.plugin.immich.ImmichMiniAppPlugin.APP_ID,
            appDisplayName = "Immich",
            onDismiss = { showDesktopPermissions = false },
        )
    }

    if (showGalleryPreview && activeConfig != null) {
        ImmichAssetPickerSheet(
            config = activeConfig,
            maxSelection = 1,
            onAssetsSelected = { showGalleryPreview = false },
            onError = { message ->
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showGalleryPreview = false },
        )
    }
}

@Composable
private fun ImmichLibraryPreviewWindow(
    config: ImmichConnectionConfig,
    onOpenFullGallery: () -> Unit,
) {
    var refreshNonce by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var previews by remember { mutableStateOf<List<ImmichPreviewEntry>>(emptyList()) }

    LaunchedEffect(config.credentialId, config.serverUrl, config.apiKey, refreshNonce) {
        isLoading = true
        errorMessage = null
        val loaded = loadImmichPreviewEntries(config)
        isLoading = false
        loaded.fold(
            onSuccess = { previews = it },
            onFailure = { err ->
                previews = emptyList()
                errorMessage = err.message ?: "Unable to connect to Immich"
            },
        )
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().testTag("apps_immich_preview_window"),
    ) {
        Column(
            modifier = Modifier.padding(12.dp).animateContentSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Library preview",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = { refreshNonce++ },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Refresh Immich preview",
                        modifier = Modifier.size(18.dp),
                    )
                }
                TextButton(onClick = onOpenFullGallery) {
                    Icon(
                        imageVector = Icons.Default.OpenInFull,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Browse")
                }
            }

            when {
                isLoading -> {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            repeat(2) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    repeat(PREVIEW_COLUMNS) {
                                        Box(
                                            modifier =
                                                Modifier
                                                    .weight(1f)
                                                    .aspectRatio(1f)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f)),
                                        )
                                    }
                                }
                            }
                        }
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                }
                errorMessage != null -> {
                    Text(
                        text = errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
                previews.isEmpty() -> {
                    Text(
                        text = "No recent media found on this server.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
                else -> {
                    ImmichPreviewGrid(
                        previews = previews,
                        onItemClick = onOpenFullGallery,
                    )
                }
            }
        }
    }
}

@Composable
private fun ImmichPreviewGrid(
    previews: List<ImmichPreviewEntry>,
    onItemClick: () -> Unit,
) {
    val rows = previews.chunked(PREVIEW_COLUMNS)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                rowItems.forEach { entry ->
                    Box(
                        modifier =
                            Modifier
                                .weight(1f)
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                .clickable(onClick = onItemClick),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (entry.thumbnail != null) {
                            Image(
                                bitmap = entry.thumbnail,
                                contentDescription = entry.asset.originalFileName,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        if (entry.asset.isVideo) {
                            Box(
                                modifier =
                                    Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(4.dp)
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.6f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = "Video",
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }
                }
                repeat(PREVIEW_COLUMNS - rowItems.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun ImmichToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            modifier = Modifier.testTag(testTag),
        )
    }
}

private suspend fun loadImmichPreviewEntries(
    config: ImmichConnectionConfig,
): Result<List<ImmichPreviewEntry>> =
    withContext(Dispatchers.IO) {
        ImmichClient
            .listAssets(
                serverUrl = config.serverUrl,
                apiKey = config.apiKey,
                page = 1,
                size = PREVIEW_ASSET_COUNT,
            ).map { assets ->
                coroutineScope {
                    assets
                        .map { asset ->
                            async {
                                val bytes =
                                    ImmichClient.getThumbnailBytes(
                                        serverUrl = config.serverUrl,
                                        apiKey = config.apiKey,
                                        assetId = asset.id,
                                    )
                                val bitmap =
                                    bytes?.let {
                                        runCatching {
                                            BitmapFactory.decodeByteArray(
                                                it,
                                                0,
                                                it.size,
                                                BitmapFactory.Options().apply {
                                                    inPreferredConfig = Bitmap.Config.RGB_565
                                                },
                                            )?.asImageBitmap()
                                        }.getOrNull()
                                    }
                                ImmichPreviewEntry(asset = asset, thumbnail = bitmap)
                            }
                        }.awaitAll()
                }
            }
    }
