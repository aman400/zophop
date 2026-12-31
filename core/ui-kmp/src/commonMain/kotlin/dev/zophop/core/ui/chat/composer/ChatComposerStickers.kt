package dev.zophop.core.ui.chat.composer

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.SentimentSatisfiedAlt
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * A single sticker asset exposed by a [StickerPackProvider].
 */
@Immutable
data class StickerItem(
    val id: String,
    val label: String,
    val mimeType: String,
    val uriOrPath: String,
    val previewEmoji: String? = null,
    val isAnimated: Boolean = false,
)

/**
 * Logical group of stickers displayed as a tab inside the composer sticker tray.
 */
@Immutable
data class StickerPack(
    val id: String,
    val title: String,
    val iconEmoji: String,
    val stickers: List<StickerItem>,
)

/**
 * Pluggable data source for the in-app composer sticker tray.
 */
@Stable
interface StickerPackProvider {
    val packs: StateFlow<List<StickerPack>>
    val recentStickers: StateFlow<List<StickerItem>>
    val onImportStickerClick: (() -> Unit)? get() = null

    fun onStickerUsed(sticker: StickerItem)
}

/**
 * Lightweight in-memory [StickerPackProvider] suitable as a default fallback or in tests.
 * Deduplicates and caps [recentStickers] in most-recently-used order.
 */
@Stable
class InMemoryStickerPackProvider(
    initialPacks: List<StickerPack> = emptyList(),
    initialRecents: List<StickerItem> = emptyList(),
    private val maxRecents: Int = 24,
    override val onImportStickerClick: (() -> Unit)? = null,
) : StickerPackProvider {
    private val _packs = MutableStateFlow(initialPacks)
    override val packs: StateFlow<List<StickerPack>> = _packs.asStateFlow()

    private val _recentStickers = MutableStateFlow(initialRecents.take(maxRecents))
    override val recentStickers: StateFlow<List<StickerItem>> = _recentStickers.asStateFlow()

    fun setPacks(newPacks: List<StickerPack>) {
        _packs.value = newPacks
    }

    override fun onStickerUsed(sticker: StickerItem) {
        _recentStickers.update { existing ->
            (listOf(sticker) + existing.filterNot { it.id == sticker.id }).take(maxRecents)
        }
    }
}

private const val RECENTS_PACK_ID = "__recents__"

/**
 * Shared KMP sticker tray rendered identically inside Android and Desktop bottom panels.
 */
@Composable
fun ChatComposerStickerTray(
    provider: StickerPackProvider,
    style: ChatComposerStyle,
    onStickerSelected: (StickerItem) -> Unit,
    modifier: Modifier = Modifier,
    stickerThumbnail: (@Composable (StickerItem, Modifier) -> Unit)? = null,
) {
    val packs by provider.packs.collectAsState()
    val recents by provider.recentStickers.collectAsState()
    val defaultTabId =
        remember(packs, recents.isNotEmpty()) {
            when {
                recents.isNotEmpty() -> RECENTS_PACK_ID
                packs.isNotEmpty() -> packs.first().id
                else -> RECENTS_PACK_ID
            }
        }
    var selectedPackId by remember(defaultTabId) { mutableStateOf(defaultTabId) }
    val activeStickers =
        remember(selectedPackId, packs, recents) {
            if (selectedPackId == RECENTS_PACK_ID) {
                recents
            } else {
                packs.firstOrNull { it.id == selectedPackId }?.stickers.orEmpty()
            }
        }

    Column(modifier = modifier.fillMaxSize()) {
        if (packs.isNotEmpty() || recents.isNotEmpty() || provider.onImportStickerClick != null) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (recents.isNotEmpty()) {
                    FilterChip(
                        selected = selectedPackId == RECENTS_PACK_ID,
                        onClick = { selectedPackId = RECENTS_PACK_ID },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.History,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                            )
                        },
                        label = { Text("Recent", style = MaterialTheme.typography.labelSmall) },
                        colors =
                            FilterChipDefaults.filterChipColors(
                                selectedContainerColor = style.accentColor.copy(alpha = 0.16f),
                                selectedLabelColor = style.accentColor,
                                selectedLeadingIconColor = style.accentColor,
                            ),
                    )
                }
                packs.forEach { pack ->
                    FilterChip(
                        selected = selectedPackId == pack.id,
                        onClick = { selectedPackId = pack.id },
                        label = {
                            Text(
                                text = "${pack.iconEmoji} ${pack.title}".trim(),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                            )
                        },
                        colors =
                            FilterChipDefaults.filterChipColors(
                                selectedContainerColor = style.accentColor.copy(alpha = 0.16f),
                                selectedLabelColor = style.accentColor,
                            ),
                    )
                }
                provider.onImportStickerClick?.let { onImport ->
                    FilterChip(
                        selected = false,
                        onClick = onImport,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Add,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                            )
                        },
                        label = { Text("Add", style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = style.dividerColor)
        }

        if (activeStickers.isEmpty()) {
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth().padding(20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.SentimentSatisfiedAlt,
                        contentDescription = null,
                        tint = style.metaColor.copy(alpha = 0.7f),
                        modifier = Modifier.size(32.dp),
                    )
                    Text(
                        text = "No stickers yet",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = style.textColor,
                    )
                    Text(
                        text = "Pick stickers or GIFs from your keyboard, or add a sticker pack.",
                        style = MaterialTheme.typography.bodySmall,
                        color = style.metaColor,
                        textAlign = TextAlign.Center,
                    )
                    provider.onImportStickerClick?.let { onImport ->
                        Spacer(Modifier.height(2.dp))
                        OutlinedButton(
                            onClick = onImport,
                            border = BorderStroke(0.8.dp, style.accentColor.copy(alpha = 0.5f)),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Add,
                                contentDescription = null,
                                tint = style.accentColor,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Add sticker",
                                color = style.accentColor,
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 68.dp),
                contentPadding = PaddingValues(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) {
                items(
                    items = activeStickers,
                    key = { it.id },
                ) { sticker ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = style.textColor.copy(alpha = 0.04f),
                        modifier =
                            Modifier
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    provider.onStickerUsed(sticker)
                                    onStickerSelected(sticker)
                                },
                    ) {
                        Box(
                            modifier = Modifier.fillMaxSize().padding(6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            when {
                                stickerThumbnail != null -> stickerThumbnail(sticker, Modifier.fillMaxSize())
                                !sticker.previewEmoji.isNullOrBlank() ->
                                    Text(
                                        text = sticker.previewEmoji,
                                        fontSize = 32.sp,
                                    )
                                else ->
                                    Box(
                                        modifier =
                                            Modifier
                                                .fillMaxSize()
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(Color.Transparent),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = sticker.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = style.metaColor,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                            }
                        }
                    }
                }
            }
        }
    }
}
