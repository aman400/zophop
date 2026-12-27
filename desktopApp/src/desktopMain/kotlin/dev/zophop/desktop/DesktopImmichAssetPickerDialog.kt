package dev.zophop.desktop

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image as SkiaImage
import java.io.ByteArrayInputStream
import java.util.Collections
import javax.imageio.ImageIO

private const val DESKTOP_IMMICH_PAGE_SIZE = 60
private const val DESKTOP_IMMICH_THUMB_CACHE_MAX = 360
private const val DESKTOP_IMMICH_THUMB_DEBOUNCE_MS = 45L

private val desktopImmichThumbSemaphore = Semaphore(6)

private enum class ImmichAssetFilter(
    val label: String,
    val apiType: String?,
) {
    ALL("All", null),
    PHOTOS("Photos", "IMAGE"),
    VIDEOS("Videos", "VIDEO"),
}

private object DesktopImmichThumbnailCache {
    private val cache =
        Collections.synchronizedMap(
            object : LinkedHashMap<String, ImageBitmap>(64, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean =
                    size > DESKTOP_IMMICH_THUMB_CACHE_MAX
            },
        )

    fun get(key: String): ImageBitmap? = cache[key]

    fun put(
        key: String,
        bitmap: ImageBitmap,
    ) {
        cache[key] = bitmap
    }
}

private fun decodeImmichThumbnail(bytes: ByteArray): ImageBitmap? {
    if (bytes.isEmpty()) return null
    return runCatching {
        SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap()
    }.getOrNull()
        ?: runCatching {
            ImageIO.read(ByteArrayInputStream(bytes))?.toComposeImageBitmap()
        }.getOrNull()
}

private fun formatImmichDuration(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isBlank() || trimmed == "0:00:00.00000" || trimmed == "0:00:00.000000") return ""
    val withoutMillis = trimmed.substringBefore('.')
    val parts = withoutMillis.split(':')
    if (parts.size != 3) return withoutMillis
    val h = parts[0].toIntOrNull() ?: 0
    val m = parts[1].toIntOrNull() ?: 0
    val s = parts[2].toIntOrNull() ?: 0
    if (h == 0 && m == 0 && s == 0) return ""
    return if (h > 0) {
        "%d:%02d:%02d".format(h, m, s)
    } else {
        "%d:%02d".format(m, s)
    }
}

@Composable
internal fun DesktopImmichAssetPickerDialog(
    configs: List<DesktopImmichConnectionConfig>,
    maxSelection: Int,
    onAssetsSelected: (config: DesktopImmichConnectionConfig, assets: List<DesktopImmichAssetItem>) -> Unit,
    onError: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    if (configs.isEmpty()) return
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()
    var activeConfigId by remember(configs) { mutableStateOf(configs.first().credentialId) }
    val activeConfig = configs.firstOrNull { it.credentialId == activeConfigId } ?: configs.first()
    var showAccountMenu by remember { mutableStateOf(false) }

    var query by remember { mutableStateOf("") }
    var submittedQuery by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(ImmichAssetFilter.ALL) }
    var refreshNonce by remember { mutableIntStateOf(0) }

    var assets by remember { mutableStateOf<List<DesktopImmichAssetItem>>(emptyList()) }
    var currentPage by remember { mutableIntStateOf(1) }
    var hasMore by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(true) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var thumbnailError by remember { mutableStateOf<String?>(null) }

    val selectedIds = remember { mutableStateListOf<String>() }

    LaunchedEffect(activeConfig.serverUrl, activeConfig.apiKey, submittedQuery, filter, refreshNonce) {
        isLoading = true
        isLoadingMore = false
        loadError = null
        thumbnailError = null
        currentPage = 1
        val res =
            withContext(Dispatchers.IO) {
                DesktopImmichClient.listAssets(
                    serverUrl = activeConfig.serverUrl,
                    apiKey = activeConfig.apiKey,
                    page = 1,
                    size = DESKTOP_IMMICH_PAGE_SIZE,
                    query = submittedQuery,
                    type = filter.apiType,
                )
            }
        isLoading = false
        res.fold(
            onSuccess = { loaded ->
                assets = loaded
                hasMore = loaded.size >= DESKTOP_IMMICH_PAGE_SIZE
            },
            onFailure = { err ->
                assets = emptyList()
                hasMore = false
                loadError = err.message ?: "Failed to load Immich library"
            },
        )
    }

    fun loadNextPage() {
        if (isLoading || isLoadingMore || !hasMore) return
        isLoadingMore = true
        val nextPage = currentPage + 1
        scope.launch {
            val res =
                withContext(Dispatchers.IO) {
                    DesktopImmichClient.listAssets(
                        serverUrl = activeConfig.serverUrl,
                        apiKey = activeConfig.apiKey,
                        page = nextPage,
                        size = DESKTOP_IMMICH_PAGE_SIZE,
                        query = submittedQuery,
                        type = filter.apiType,
                    )
                }
            isLoadingMore = false
            res.fold(
                onSuccess = { loaded ->
                    val existing = assets.mapTo(HashSet()) { it.id }
                    val unique = loaded.filterNot { it.id in existing }
                    assets = assets + unique
                    currentPage = nextPage
                    hasMore = loaded.size >= DESKTOP_IMMICH_PAGE_SIZE
                },
                onFailure = { err ->
                    onError(err.message ?: "Failed to load more Immich assets")
                },
            )
        }
    }

    fun attachSelectedAndClose() {
        if (selectedIds.isEmpty()) return
        val byId = assets.associateBy { it.id }
        val chosenAssets = selectedIds.mapNotNull { byId[it] }
        if (chosenAssets.isNotEmpty()) {
            onAssetsSelected(activeConfig, chosenAssets)
        }
    }

    LaunchedEffect(gridState, assets.size, hasMore, isLoading, isLoadingMore) {
        snapshotFlow {
            val layoutInfo = gridState.layoutInfo
            val totalItems = layoutInfo.totalItemsCount
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            totalItems > 0 && lastVisible >= totalItems - 10
        }
            .distinctUntilChanged()
            .filter { it }
            .collect {
                if (hasMore && !isLoading && !isLoadingMore) {
                    loadNextPage()
                }
            }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier =
                Modifier
                    .width(780.dp)
                    .heightIn(min = 500.dp, max = 680.dp)
                    .padding(16.dp),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFEA580C).copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.PhotoLibrary,
                            contentDescription = null,
                            tint = Color(0xFFEA580C),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Share from Immich",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "${activeConfig.name} • ${activeConfig.serverUrl}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (configs.size > 1) {
                        Box {
                            OutlinedButton(
                                onClick = { showAccountMenu = true },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text("Switch Server", fontSize = 12.sp)
                            }
                            DropdownMenu(
                                expanded = showAccountMenu,
                                onDismissRequest = { showAccountMenu = false },
                            ) {
                                configs.forEach { cfg ->
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(cfg.name, fontWeight = FontWeight.Medium)
                                                Text(
                                                    cfg.serverUrl,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        },
                                        onClick = {
                                            showAccountMenu = false
                                            if (cfg.credentialId != activeConfig.credentialId) {
                                                activeConfigId = cfg.credentialId
                                                selectedIds.clear()
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                    IconButton(
                        onClick = { refreshNonce++ },
                        enabled = !isLoading,
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Search & type filters
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Search Immich (e.g. beach, sunset)…") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (query.isNotEmpty()) {
                                    IconButton(
                                        onClick = {
                                            query = ""
                                            submittedQuery = ""
                                        },
                                        modifier = Modifier.size(30.dp),
                                    ) {
                                        Icon(Icons.Default.Close, contentDescription = "Clear", modifier = Modifier.size(16.dp))
                                    }
                                }
                                IconButton(
                                    onClick = { submittedQuery = query },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(Icons.Default.Search, contentDescription = "Search", modifier = Modifier.size(18.dp))
                                }
                            }
                        },
                        modifier =
                            Modifier
                                .weight(1f)
                                .onPreviewKeyEvent { event ->
                                    if (event.type == KeyEventType.KeyDown &&
                                        (event.key == Key.Enter || event.key == Key.NumPadEnter)
                                    ) {
                                        submittedQuery = query
                                        true
                                    } else {
                                        false
                                    }
                                },
                    )
                    ImmichAssetFilter.entries.forEach { option ->
                        FilterChip(
                            selected = filter == option,
                            onClick = { filter = option },
                            label = { Text(option.label) },
                        )
                    }
                }

                // Grid content
                Column(modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 20.dp)) {
                    thumbnailError?.let { errMsg ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = "Thumbnails unavailable: $errMsg",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                    Box(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                    when {
                        isLoading -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CircularProgressIndicator()
                                Text(
                                    text = "Loading Immich library…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        loadError != null -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(28.dp),
                                )
                                Text(
                                    text = loadError ?: "Unable to load Immich library",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error,
                                )
                                OutlinedButton(onClick = { refreshNonce++ }) {
                                    Text("Retry")
                                }
                            }
                        }
                        assets.isEmpty() -> {
                            Text(
                                text = "No Immich assets found",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        else -> {
                            LazyVerticalGrid(
                                state = gridState,
                                columns = GridCells.Adaptive(minSize = 132.dp),
                                contentPadding = PaddingValues(bottom = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                items(
                                    items = assets,
                                    key = { "${activeConfig.credentialId}_${it.id}" },
                                    contentType = { "tile" },
                                ) { asset ->
                                    val selectionIdx = selectedIds.indexOf(asset.id)
                                    val isSelected = selectionIdx >= 0
                                    DesktopImmichAssetTile(
                                        config = activeConfig,
                                        asset = asset,
                                        selectionNumber = if (isSelected) selectionIdx + 1 else null,
                                        enabled = true,
                                        onThumbnailError = { msg ->
                                            if (thumbnailError == null) thumbnailError = msg
                                        },
                                        onClick = {
                                            if (isSelected) {
                                                selectedIds.remove(asset.id)
                                            } else if (selectedIds.size < maxSelection) {
                                                selectedIds.add(asset.id)
                                            } else {
                                                onError("You can select up to $maxSelection items at once")
                                            }
                                        },
                                    )
                                }
                                if (hasMore) {
                                    item(
                                        span = { GridItemSpan(maxLineSpan) },
                                        contentType = "footer",
                                    ) {
                                        Box(
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            OutlinedButton(
                                                onClick = { loadNextPage() },
                                                enabled = !isLoadingMore,
                                                shape = RoundedCornerShape(10.dp),
                                            ) {
                                                if (isLoadingMore) {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.size(15.dp),
                                                        strokeWidth = 2.dp,
                                                    )
                                                    Spacer(Modifier.width(8.dp))
                                                    Text("Loading…")
                                                } else {
                                                    Text("Load more")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Footer action bar
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text =
                            if (selectedIds.isEmpty()) {
                                "Select up to $maxSelection photos or videos"
                            } else {
                                "${selectedIds.size} selected • Downloads in chat window"
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (selectedIds.isNotEmpty()) {
                        TextButton(onClick = { selectedIds.clear() }) {
                            Text("Clear")
                        }
                    }
                    TextButton(onClick = onDismiss) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = { attachSelectedAndClose() },
                        enabled = selectedIds.isNotEmpty(),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        val count = selectedIds.size
                        Text(if (count > 0) "Attach ($count)" else "Attach")
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopImmichAssetTile(
    config: DesktopImmichConnectionConfig,
    asset: DesktopImmichAssetItem,
    selectionNumber: Int?,
    enabled: Boolean,
    onThumbnailError: (String) -> Unit,
    onClick: () -> Unit,
) {
    val cacheKey = "${config.credentialId}:${asset.id}"
    val cached = remember(cacheKey) { DesktopImmichThumbnailCache.get(cacheKey) }
    val bitmap by produceState<ImageBitmap?>(initialValue = cached, key1 = cacheKey) {
        if (value == null) {
            // Brief debounce avoids flooding OkHttp when scrolling rapidly past tiles.
            delay(DESKTOP_IMMICH_THUMB_DEBOUNCE_MS)
            val outcome =
                withContext(Dispatchers.IO) {
                    desktopImmichThumbSemaphore.withPermit {
                        DesktopImmichClient.getThumbnailResult(config.serverUrl, config.apiKey, asset.id).mapCatching { bytes ->
                            decodeImmichThumbnail(bytes) ?: error("Failed to decode thumbnail image")
                        }
                    }
                }
            outcome.fold(
                onSuccess = { decoded ->
                    DesktopImmichThumbnailCache.put(cacheKey, decoded)
                    value = decoded
                },
                onFailure = { err ->
                    val msg = err.message ?: "Request failed"
                    System.err.println("[Immich] Thumbnail ${asset.id} failed: $msg")
                    onThumbnailError(msg)
                },
            )
        }
    }

    val isSelected = selectionNumber != null
    val durationLabel = remember(asset.duration) { formatImmichDuration(asset.duration) }
    val borderColor = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val borderWidth = if (isSelected) 2.5.dp else 0.5.dp

    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(borderWidth, borderColor, RoundedCornerShape(10.dp))
                .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!,
                contentDescription = asset.originalFileName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                imageVector = if (asset.isVideo) Icons.Default.PlayArrow else Icons.Default.PhotoLibrary,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.size(26.dp),
            )
        }

        if (isSelected) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
            )
        }

        if (asset.isVideo) {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = Color.Black.copy(alpha = 0.65f),
                modifier = Modifier.align(Alignment.BottomStart).padding(6.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Video",
                        tint = Color.White,
                        modifier = Modifier.size(13.dp),
                    )
                    if (durationLabel.isNotBlank()) {
                        Text(
                            text = durationLabel,
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }

        // Selection badge
        Box(
            modifier =
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(
                        if (isSelected) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.42f),
                    )
                    .border(
                        width = 1.5.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else Color.White.copy(alpha = 0.85f),
                        shape = CircleShape,
                    ),
            contentAlignment = Alignment.Center,
        ) {
            if (selectionNumber != null) {
                Text(
                    text = selectionNumber.toString(),
                    color = MaterialTheme.colorScheme.onPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}
