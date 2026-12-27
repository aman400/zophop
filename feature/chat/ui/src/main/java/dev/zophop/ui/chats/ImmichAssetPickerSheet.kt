package dev.zophop.ui.chats

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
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
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val IMMICH_PICKER_PAGE_SIZE = 60
private const val IMMICH_LOAD_MORE_THRESHOLD = 9
private const val IMMICH_THUMB_DEBOUNCE_MS = 45L
private const val IMMICH_MAX_SELECTION_DEFAULT = 30

private val immichThumbSemaphore = Semaphore(6)
private val immichThumbDecodeOpts =
    BitmapFactory.Options().apply {
        inPreferredConfig = Bitmap.Config.RGB_565
    }

private enum class ImmichMobileFilter(
    val label: String,
    val apiType: String?,
) {
    ALL("All", null),
    PHOTOS("Photos", "IMAGE"),
    VIDEOS("Videos", "VIDEO"),
}

private data class ImmichDateGroup(
    val key: String,
    val label: String,
    val items: List<ImmichAssetItem>,
)

private object ImmichThumbnailCache {
    // Cap thumbnail cache at ~24 MB so scrolling back stays instant without re-decoding.
    private val cache =
        object : LruCache<String, ImageBitmap>(24 * 1024 * 1024) {
            override fun sizeOf(
                key: String,
                value: ImageBitmap,
            ): Int = (value.width * value.height * 2).coerceAtLeast(1)
        }

    fun get(id: String): ImageBitmap? = cache.get(id)

    fun put(
        id: String,
        bmp: ImageBitmap,
    ) {
        cache.put(id, bmp)
    }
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
        "%d:%02d:%02d".format(Locale.US, h, m, s)
    } else {
        "%d:%02d".format(Locale.US, m, s)
    }
}

private fun groupAssetsByDate(assets: List<ImmichAssetItem>): List<ImmichDateGroup> {
    if (assets.isEmpty()) return emptyList()
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val yesterday = today.minusDays(1)
    val sameYearFormatter = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault())
    val olderYearFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault())

    val groups = LinkedHashMap<String, Pair<String, MutableList<ImmichAssetItem>>>()
    assets.forEach { asset ->
        val localDate =
            runCatching {
                Instant.parse(asset.fileCreatedAt).atZone(zone).toLocalDate()
            }.getOrNull()
        val (key, label) =
            when {
                localDate == null -> "other" to "Library"
                localDate == today -> localDate.toString() to "Today"
                localDate == yesterday -> localDate.toString() to "Yesterday"
                localDate.year == today.year -> localDate.toString() to localDate.format(sameYearFormatter)
                else -> localDate.toString() to localDate.format(olderYearFormatter)
            }
        groups.getOrPut(key) { label to mutableListOf() }.second.add(asset)
    }
    return groups.entries.map { (key, value) ->
        ImmichDateGroup(key = key, label = value.first, items = value.second)
    }
}

@Composable
internal fun ImmichAssetPickerSheet(
    config: ImmichConnectionConfig,
    maxSelection: Int = IMMICH_MAX_SELECTION_DEFAULT,
    onAssetsSelected: (List<ImmichAssetItem>) -> Unit,
    onError: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()
    var query by remember { mutableStateOf("") }
    var submittedQuery by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(ImmichMobileFilter.ALL) }
    var refreshNonce by remember { mutableIntStateOf(0) }
    var assets by remember { mutableStateOf<List<ImmichAssetItem>>(emptyList()) }
    var currentPage by remember { mutableIntStateOf(1) }
    var hasMore by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(true) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var loadMoreError by remember { mutableStateOf<String?>(null) }
    var thumbnailError by remember { mutableStateOf<String?>(null) }

    val selectedIds = remember { mutableStateListOf<String>() }

    val dateGroups =
        remember(assets, submittedQuery) {
            if (submittedQuery.isNotBlank()) {
                emptyList()
            } else {
                groupAssetsByDate(assets)
            }
        }

    LaunchedEffect(config.serverUrl, config.apiKey, submittedQuery, filter, refreshNonce) {
        isLoading = true
        isLoadingMore = false
        loadError = null
        loadMoreError = null
        thumbnailError = null
        currentPage = 1
        hasMore = false
        val res =
            withContext(Dispatchers.IO) {
                ImmichApiClient.listAssets(
                    serverUrl = config.serverUrl,
                    apiKey = config.apiKey,
                    page = 1,
                    size = IMMICH_PICKER_PAGE_SIZE,
                    query = submittedQuery,
                    type = filter.apiType,
                )
            }
        isLoading = false
        res.fold(
            onSuccess = { loaded ->
                assets = loaded
                hasMore = loaded.size >= IMMICH_PICKER_PAGE_SIZE
                if (loaded.isNotEmpty()) {
                    gridState.scrollToItem(0)
                }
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
        loadMoreError = null
        val nextPage = currentPage + 1
        val querySnapshot = submittedQuery
        val filterSnapshot = filter
        scope.launch {
            val res =
                withContext(Dispatchers.IO) {
                    ImmichApiClient.listAssets(
                        serverUrl = config.serverUrl,
                        apiKey = config.apiKey,
                        page = nextPage,
                        size = IMMICH_PICKER_PAGE_SIZE,
                        query = querySnapshot,
                        type = filterSnapshot.apiType,
                    )
                }
            if (querySnapshot != submittedQuery || filterSnapshot != filter) return@launch
            isLoadingMore = false
            res.fold(
                onSuccess = { loaded ->
                    val existing = assets.mapTo(HashSet()) { it.id }
                    val unique = loaded.filterNot { it.id in existing }
                    assets = assets + unique
                    currentPage = nextPage
                    hasMore = loaded.size >= IMMICH_PICKER_PAGE_SIZE && unique.isNotEmpty()
                },
                onFailure = { err ->
                    loadMoreError = err.message ?: "Failed to load more assets"
                },
            )
        }
    }

    val toggleSelection: (ImmichAssetItem) -> Unit = { asset ->
        val idx = selectedIds.indexOf(asset.id)
        if (idx >= 0) {
            selectedIds.removeAt(idx)
        } else if (selectedIds.size < maxSelection) {
            selectedIds.add(asset.id)
        } else {
            onError("You can select up to $maxSelection items at once")
        }
    }

    val attachSelected: () -> Unit = {
        val byId = assets.associateBy { it.id }
        val chosen = selectedIds.mapNotNull { byId[it] }
        if (chosen.isNotEmpty()) {
            onAssetsSelected(chosen)
        }
    }

    LaunchedEffect(gridState, assets.size, hasMore, isLoading, isLoadingMore) {
        snapshotFlow {
            val layoutInfo = gridState.layoutInfo
            val totalItems = layoutInfo.totalItemsCount
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            totalItems > 0 && lastVisible >= totalItems - IMMICH_LOAD_MORE_THRESHOLD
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
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.background,
            modifier =
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding(),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top header with Immich brand icon
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                    ImmichBrandIcon(size = 26.dp)
                    Spacer(Modifier.width(6.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Immich",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val subtitle =
                            buildString {
                                append(config.name.ifBlank { "Connected" })
                                if (!isLoading && assets.isNotEmpty()) {
                                    append(" • ")
                                    append(assets.size)
                                    if (hasMore) append("+")
                                    append(" items")
                                }
                            }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(
                        onClick = { refreshNonce++ },
                        enabled = !isLoading,
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                    }
                }

                // Rounded pill search bar
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 4.dp),
                ) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                        Box(
                            modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (query.isEmpty()) {
                                Text(
                                    text = "Search photos, videos, places…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            BasicTextField(
                                value = query,
                                onValueChange = { query = it },
                                singleLine = true,
                                textStyle =
                                    MaterialTheme.typography.bodyMedium.copy(
                                        color = MaterialTheme.colorScheme.onSurface,
                                    ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions =
                                    KeyboardActions(
                                        onSearch = {
                                            submittedQuery = query
                                            focusManager.clearFocus()
                                        },
                                    ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (query.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    query = ""
                                    submittedQuery = ""
                                },
                                modifier = Modifier.size(34.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Clear search",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }

                // Media type filter chips
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ImmichMobileFilter.entries.forEach { option ->
                        val isSelected = filter == option
                        FilterChip(
                            selected = isSelected,
                            onClick = { filter = option },
                            label = { Text(option.label) },
                            leadingIcon =
                                when (option) {
                                    ImmichMobileFilter.ALL -> null
                                    ImmichMobileFilter.PHOTOS -> {
                                        {
                                            Icon(
                                                imageVector = Icons.Default.Image,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                    ImmichMobileFilter.VIDEOS -> {
                                        {
                                            Icon(
                                                imageVector = Icons.Default.Videocam,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                },
                            shape = RoundedCornerShape(20.dp),
                            colors =
                                FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                ),
                        )
                    }
                }

                thumbnailError?.let { errMsg ->
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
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

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    modifier = Modifier.padding(top = 2.dp),
                )

                // Content grid
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        isLoading -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                ImmichBrandIcon(size = 42.dp)
                                CircularProgressIndicator(
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(28.dp),
                                )
                                Text(
                                    text = "Loading Immich library…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        loadError != null -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.padding(32.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(36.dp),
                                )
                                Text(
                                    text = loadError ?: "Unable to load Immich",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.Center,
                                )
                                OutlinedButton(
                                    onClick = { refreshNonce++ },
                                    shape = RoundedCornerShape(20.dp),
                                ) {
                                    Text("Retry")
                                }
                            }
                        }
                        assets.isEmpty() -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(32.dp),
                            ) {
                                ImmichBrandIcon(size = 42.dp, modifier = Modifier.alpha(0.55f))
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text =
                                        if (submittedQuery.isNotBlank()) {
                                            "No matches for \"$submittedQuery\""
                                        } else {
                                            "No ${filter.label.lowercase(Locale.ROOT)} found"
                                        },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.Center,
                                )
                                if (submittedQuery.isNotBlank()) {
                                    TextButton(
                                        onClick = {
                                            query = ""
                                            submittedQuery = ""
                                        },
                                    ) {
                                        Text("Clear search")
                                    }
                                }
                            }
                        }
                        else -> {
                            LazyVerticalGrid(
                                state = gridState,
                                columns = GridCells.Fixed(3),
                                contentPadding =
                                    PaddingValues(
                                        start = 3.dp,
                                        end = 3.dp,
                                        top = 4.dp,
                                        bottom = if (selectedIds.isNotEmpty()) 84.dp else 12.dp,
                                    ),
                                horizontalArrangement = Arrangement.spacedBy(2.5.dp),
                                verticalArrangement = Arrangement.spacedBy(2.5.dp),
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                if (dateGroups.isNotEmpty()) {
                                    dateGroups.forEach { group ->
                                        item(
                                            key = "hdr_${group.key}",
                                            span = { GridItemSpan(maxLineSpan) },
                                            contentType = "header",
                                        ) {
                                            Text(
                                                text = group.label,
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier =
                                                    Modifier
                                                        .fillMaxWidth()
                                                        .padding(start = 11.dp, end = 11.dp, top = 12.dp, bottom = 6.dp),
                                            )
                                        }
                                        items(
                                            items = group.items,
                                            key = { it.id },
                                            contentType = { "tile" },
                                        ) { asset ->
                                            val selIdx = selectedIds.indexOf(asset.id)
                                            ImmichAssetGridTile(
                                                config = config,
                                                asset = asset,
                                                selectionNumber = if (selIdx >= 0) selIdx + 1 else null,
                                                onThumbnailError = { msg ->
                                                    if (thumbnailError == null) thumbnailError = msg
                                                },
                                                onClick = { toggleSelection(asset) },
                                            )
                                        }
                                    }
                                } else {
                                    items(
                                        items = assets,
                                        key = { it.id },
                                        contentType = { "tile" },
                                    ) { asset ->
                                        val selIdx = selectedIds.indexOf(asset.id)
                                        ImmichAssetGridTile(
                                            config = config,
                                            asset = asset,
                                            selectionNumber = if (selIdx >= 0) selIdx + 1 else null,
                                            onThumbnailError = { msg ->
                                                if (thumbnailError == null) thumbnailError = msg
                                            },
                                            onClick = { toggleSelection(asset) },
                                        )
                                    }
                                }
                                if (isLoadingMore || loadMoreError != null) {
                                    item(
                                        span = { GridItemSpan(maxLineSpan) },
                                        contentType = "footer",
                                    ) {
                                        Box(
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (isLoadingMore) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(24.dp),
                                                    strokeWidth = 2.dp,
                                                )
                                            } else {
                                                TextButton(onClick = { loadNextPage() }) {
                                                    Text(loadMoreError ?: "Retry loading more")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Bottom multi-select action bar
                    androidx.compose.animation.AnimatedVisibility(
                        visible = selectedIds.isNotEmpty(),
                        enter = fadeIn(tween(150)) + slideInVertically { it / 2 },
                        exit = fadeOut(tween(120)) + slideOutVertically { it / 2 },
                        modifier = Modifier.align(Alignment.BottomCenter),
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            tonalElevation = 6.dp,
                            shadowElevation = 6.dp,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                                Row(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = "${selectedIds.size} selected",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(onClick = { selectedIds.clear() }) {
                                        Text("Clear")
                                    }
                                    Button(
                                        onClick = attachSelected,
                                        shape = RoundedCornerShape(20.dp),
                                    ) {
                                        Text("Attach (${selectedIds.size})")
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

@Composable
private fun ImmichAssetGridTile(
    config: ImmichConnectionConfig,
    asset: ImmichAssetItem,
    selectionNumber: Int?,
    onThumbnailError: (String) -> Unit,
    onClick: () -> Unit,
) {
    val cached = remember(asset.id) { ImmichThumbnailCache.get(asset.id) }
    var wasCached by remember(asset.id) { mutableStateOf(cached != null) }
    val bitmap by produceState<ImageBitmap?>(initialValue = cached, key1 = asset.id) {
        if (value == null) {
            // Brief debounce avoids flooding OkHttp when flinging rapidly past tiles.
            delay(IMMICH_THUMB_DEBOUNCE_MS)
            val outcome =
                withContext(Dispatchers.IO) {
                    immichThumbSemaphore.withPermit {
                        ImmichApiClient
                            .getThumbnailResult(config.serverUrl, config.apiKey, asset.id)
                            .mapCatching { bytes ->
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, immichThumbDecodeOpts)?.asImageBitmap()
                                    ?: error("Failed to decode thumbnail")
                            }
                    }
                }
            outcome.fold(
                onSuccess = { bmp ->
                    ImmichThumbnailCache.put(asset.id, bmp)
                    value = bmp
                },
                onFailure = { err ->
                    onThumbnailError(err.message ?: "Request failed")
                },
            )
        }
    }

    val isSelected = selectionNumber != null
    val durationLabel = remember(asset.duration) { formatImmichDuration(asset.duration) }

    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .then(
                    if (isSelected) {
                        Modifier.border(2.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(4.dp))
                    } else {
                        Modifier
                    },
                )
                .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val currentBmp = bitmap
        if (currentBmp == null) {
            Icon(
                imageVector = if (asset.isVideo) Icons.Default.Videocam else Icons.Default.Image,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f),
                modifier = Modifier.size(26.dp),
            )
        } else if (wasCached) {
            Image(
                bitmap = currentBmp,
                contentDescription = asset.originalFileName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            val imageAlpha by animateFloatAsState(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 140),
                label = "ImmichTileAlpha",
                finishedListener = { wasCached = true },
            )
            Image(
                bitmap = currentBmp,
                contentDescription = asset.originalFileName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().alpha(imageAlpha),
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
                color = Color.Black.copy(alpha = 0.62f),
                modifier = Modifier.align(Alignment.BottomStart).padding(5.dp),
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
                    .padding(5.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(
                        if (isSelected) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.36f),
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
