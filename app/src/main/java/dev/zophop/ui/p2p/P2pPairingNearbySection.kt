package dev.zophop.ui.p2p

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WifiFind
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zophop.domain.model.Credential
import dev.zophop.plugin.p2p.DiscoveredMdnsPeer
import dev.zophop.plugin.p2p.P2pMdnsDiscoveryState
import java.util.Locale

internal data class NearbyPeerEntry(
    val peer: DiscoveredMdnsPeer,
    val existingCredentialName: String?,
    val isDuplicateBlocked: Boolean,
    val isRepairTarget: Boolean,
)

internal data class PartitionedNearbyPeers(
    val availablePeers: List<NearbyPeerEntry>,
    val alreadyPairedPeers: List<NearbyPeerEntry>,
)

internal fun partitionNearbyPeers(
    discoveredPeers: List<DiscoveredMdnsPeer>,
    pairedByPeerId: Map<String, Credential>,
    targetRepairCredentialId: String?,
): PartitionedNearbyPeers {
    val targetId = targetRepairCredentialId?.trim().orEmpty()
    val available = mutableListOf<NearbyPeerEntry>()
    val alreadyPaired = mutableListOf<NearbyPeerEntry>()
    val seenPeerIds = HashSet<String>()

    for (peer in discoveredPeers) {
        val normalizedId = peer.peerId.trim().lowercase(Locale.ROOT)
        if (normalizedId.isBlank() || !seenPeerIds.add(normalizedId)) continue
        val existingCred = pairedByPeerId[normalizedId]
        val isRepairTarget =
            existingCred != null &&
                targetId.isNotBlank() &&
                existingCred.id.equals(targetId, ignoreCase = true)
        val isDuplicateBlocked = existingCred != null && !isRepairTarget
        val entry =
            NearbyPeerEntry(
                peer = peer,
                existingCredentialName =
                    existingCred?.name?.ifBlank { existingCred.dataMap["deviceName"].orEmpty() },
                isDuplicateBlocked = isDuplicateBlocked,
                isRepairTarget = isRepairTarget,
            )
        if (isDuplicateBlocked) {
            alreadyPaired += entry
        } else {
            available += entry
        }
    }

    val comparator =
        compareByDescending<NearbyPeerEntry> { it.isRepairTarget }
            .thenBy { it.peer.deviceName.lowercase(Locale.ROOT) }
            .thenBy { it.peer.peerId.lowercase(Locale.ROOT) }

    return PartitionedNearbyPeers(
        availablePeers = available.sortedWith(comparator),
        alreadyPairedPeers = alreadyPaired.sortedWith(comparator),
    )
}

internal fun filterNearbyPeers(
    entries: List<NearbyPeerEntry>,
    query: String,
): List<NearbyPeerEntry> {
    val trimmed = query.trim().lowercase(Locale.ROOT)
    if (trimmed.isBlank()) return entries
    return entries.filter { entry ->
        val peer = entry.peer
        peer.deviceName.lowercase(Locale.ROOT).contains(trimmed) ||
            peer.peerId.lowercase(Locale.ROOT).contains(trimmed) ||
            peer.vpnEndpoint.lowercase(Locale.ROOT).contains(trimmed) ||
            peer.lanEndpoint.lowercase(Locale.ROOT).contains(trimmed) ||
            peer.host.lowercase(Locale.ROOT).contains(trimmed) ||
            entry.existingCredentialName.orEmpty().lowercase(Locale.ROOT).contains(trimmed)
    }
}

@Suppress("LongParameterList")
@Composable
internal fun ConnectToDeviceContent(
    discoveredPeers: List<DiscoveredMdnsPeer>,
    discoveryState: P2pMdnsDiscoveryState,
    pairedByPeerId: Map<String, Credential>,
    targetRepairCredentialId: String?,
    showAlreadyPaired: Boolean,
    peerSearchQuery: String,
    selectedPeerForPin: DiscoveredMdnsPeer?,
    pinInput: String,
    aliasInput: String,
    refreshingPeerId: String?,
    peerRowFeedback: Pair<String, String>?,
    showCameraScanner: Boolean,
    isCameraPaused: Boolean,
    scannerResetKey: Int,
    manualUri: String,
    uriValidation: QrUriValidation,
    customAlias: String,
    allowOfflineSave: Boolean,
    isWorking: Boolean,
    onRescanMdns: () -> Unit,
    onToggleShowAlreadyPaired: () -> Unit,
    onPeerSearchQueryChange: (String) -> Unit,
    onSelectPeerForPin: (DiscoveredMdnsPeer) -> Unit,
    onCancelPin: () -> Unit,
    onPinInputChange: (String) -> Unit,
    onAliasInputChange: (String) -> Unit,
    onConfirmPin: (DiscoveredMdnsPeer) -> Unit,
    onRefreshKnownPeer: (DiscoveredMdnsPeer) -> Unit,
    onToggleCamera: () -> Unit,
    onQrDetected: (String) -> Unit,
    onInvalidQrDetected: () -> Unit,
    onScanAgain: () -> Unit,
    onManualUriChange: (String) -> Unit,
    onPasteUri: () -> Unit,
    onCustomAliasChange: (String) -> Unit,
    onAllowOfflineChange: (Boolean) -> Unit,
    onSubmitQr: () -> Unit,
) {
    NearbyDiscoverySection(
        discoveredPeers = discoveredPeers,
        discoveryState = discoveryState,
        pairedByPeerId = pairedByPeerId,
        targetRepairCredentialId = targetRepairCredentialId,
        showAlreadyPaired = showAlreadyPaired,
        peerSearchQuery = peerSearchQuery,
        selectedPeerForPin = selectedPeerForPin,
        pinInput = pinInput,
        aliasInput = aliasInput,
        refreshingPeerId = refreshingPeerId,
        peerRowFeedback = peerRowFeedback,
        isWorking = isWorking,
        onRescanMdns = onRescanMdns,
        onToggleShowAlreadyPaired = onToggleShowAlreadyPaired,
        onPeerSearchQueryChange = onPeerSearchQueryChange,
        onSelectPeerForPin = onSelectPeerForPin,
        onCancelPin = onCancelPin,
        onPinInputChange = onPinInputChange,
        onAliasInputChange = onAliasInputChange,
        onConfirmPin = onConfirmPin,
        onRefreshKnownPeer = onRefreshKnownPeer,
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        HorizontalDivider(modifier = Modifier.weight(1f))
        Text(
            text = "OR",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.SemiBold,
        )
        HorizontalDivider(modifier = Modifier.weight(1f))
    }

    QrAndLinkSection(
        showCameraScanner = showCameraScanner,
        isCameraPaused = isCameraPaused,
        scannerResetKey = scannerResetKey,
        manualUri = manualUri,
        uriValidation = uriValidation,
        customAlias = customAlias,
        allowOfflineSave = allowOfflineSave,
        isWorking = isWorking,
        onToggleCamera = onToggleCamera,
        onQrDetected = onQrDetected,
        onInvalidQrDetected = onInvalidQrDetected,
        onScanAgain = onScanAgain,
        onManualUriChange = onManualUriChange,
        onPasteUri = onPasteUri,
        onCustomAliasChange = onCustomAliasChange,
        onAllowOfflineChange = onAllowOfflineChange,
        onSubmitQr = onSubmitQr,
    )
}

@Suppress("LongParameterList")
@Composable
internal fun NearbyDiscoverySection(
    discoveredPeers: List<DiscoveredMdnsPeer>,
    discoveryState: P2pMdnsDiscoveryState,
    pairedByPeerId: Map<String, Credential>,
    targetRepairCredentialId: String?,
    showAlreadyPaired: Boolean,
    peerSearchQuery: String,
    selectedPeerForPin: DiscoveredMdnsPeer?,
    pinInput: String,
    aliasInput: String,
    refreshingPeerId: String?,
    peerRowFeedback: Pair<String, String>?,
    isWorking: Boolean,
    onRescanMdns: () -> Unit,
    onToggleShowAlreadyPaired: () -> Unit,
    onPeerSearchQueryChange: (String) -> Unit,
    onSelectPeerForPin: (DiscoveredMdnsPeer) -> Unit,
    onCancelPin: () -> Unit,
    onPinInputChange: (String) -> Unit,
    onAliasInputChange: (String) -> Unit,
    onConfirmPin: (DiscoveredMdnsPeer) -> Unit,
    onRefreshKnownPeer: (DiscoveredMdnsPeer) -> Unit,
) {
    val partitioned =
        remember(discoveredPeers, pairedByPeerId, targetRepairCredentialId) {
            partitionNearbyPeers(
                discoveredPeers = discoveredPeers,
                pairedByPeerId = pairedByPeerId,
                targetRepairCredentialId = targetRepairCredentialId,
            )
        }
    val basePeers =
        remember(partitioned, showAlreadyPaired) {
            if (showAlreadyPaired) {
                partitioned.availablePeers + partitioned.alreadyPairedPeers
            } else {
                partitioned.availablePeers
            }
        }
    val filteredPeers =
        remember(basePeers, peerSearchQuery) {
            filterNearbyPeers(basePeers, peerSearchQuery)
        }
    val showSearchBar = basePeers.size > 4 || peerSearchQuery.isNotBlank()

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.WifiFind,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    val countLabel =
                        if (partitioned.alreadyPairedPeers.isNotEmpty() && !showAlreadyPaired) {
                            "${partitioned.availablePeers.size} new"
                        } else {
                            "${basePeers.size}"
                        }
                    Text(
                        text = "Nearby Devices ($countLabel)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text =
                            when {
                                discoveryState.lastErrorMessage.isNotBlank() -> discoveryState.lastErrorMessage
                                discoveryState.isDiscovering -> "Scanning local Wi-Fi via mDNS..."
                                else -> "Same-network devices appear automatically"
                            },
                        style = MaterialTheme.typography.labelSmall,
                        color =
                            if (discoveryState.lastErrorMessage.isNotBlank()) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            OutlinedButton(
                onClick = onRescanMdns,
                enabled = !isWorking,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                if (discoveryState.isDiscovering) {
                    CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 1.8.dp)
                } else {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text("Rescan", fontSize = 12.sp)
            }
        }

        if (showSearchBar) {
            OutlinedTextField(
                value = peerSearchQuery,
                onValueChange = onPeerSearchQueryChange,
                enabled = !isWorking,
                placeholder = { Text("Filter nearby devices by name, ID, or IP...") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
                trailingIcon = {
                    if (peerSearchQuery.isNotBlank()) {
                        IconButton(onClick = { onPeerSearchQueryChange("") }) {
                            Icon(
                                imageVector = Icons.Default.Clear,
                                contentDescription = "Clear filter",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                },
                singleLine = true,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .testTag("nearby_peers_search_field"),
            )
        }

        when {
            basePeers.isEmpty() -> {
                OutlinedCard(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val hiddenCount = partitioned.alreadyPairedPeers.size
                        Text(
                            text =
                                when {
                                    hiddenCount > 0 -> "No new nearby devices found"
                                    discoveryState.isDiscovering -> "Listening for nearby ZopHop devices..."
                                    else -> "No nearby devices found yet"
                                },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text =
                                if (hiddenCount > 0) {
                                    "$hiddenCount already paired ${if (hiddenCount == 1) "device is" else "devices are"} hidden. Show them to refresh IPs, or scan a QR code below."
                                } else {
                                    "Open 'My QR & PIN' on the other device on the same Wi-Fi network, or scan a QR code below."
                                },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            filteredPeers.isEmpty() -> {
                OutlinedCard(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    Text(
                        text = "No nearby devices match \"$peerSearchQuery\"",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }

            filteredPeers.size > 3 -> {
                LazyColumn(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 300.dp)
                            .testTag("nearby_peers_lazy_list"),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(
                        items = filteredPeers,
                        key = { it.peer.peerId },
                        contentType = { "nearby_peer" },
                    ) { entry ->
                        val peer = entry.peer
                        NearbyPeerCard(
                            peer = peer,
                            existingCredentialName = entry.existingCredentialName,
                            isDuplicateBlocked = entry.isDuplicateBlocked,
                            isRepairTarget = entry.isRepairTarget,
                            isPinExpanded = selectedPeerForPin?.peerId.equals(peer.peerId, ignoreCase = true),
                            pinInput = pinInput,
                            aliasInput = aliasInput,
                            isRefreshing = refreshingPeerId == peer.peerId,
                            rowFeedback = peerRowFeedback?.takeIf { it.first == peer.peerId }?.second,
                            isWorking = isWorking,
                            onSelectForPin = { onSelectPeerForPin(peer) },
                            onCancelPin = onCancelPin,
                            onPinInputChange = onPinInputChange,
                            onAliasInputChange = onAliasInputChange,
                            onConfirmPin = { onConfirmPin(peer) },
                            onRefreshKnownPeer = { onRefreshKnownPeer(peer) },
                        )
                    }
                }
            }

            else -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    filteredPeers.forEach { entry ->
                        val peer = entry.peer
                        NearbyPeerCard(
                            peer = peer,
                            existingCredentialName = entry.existingCredentialName,
                            isDuplicateBlocked = entry.isDuplicateBlocked,
                            isRepairTarget = entry.isRepairTarget,
                            isPinExpanded = selectedPeerForPin?.peerId.equals(peer.peerId, ignoreCase = true),
                            pinInput = pinInput,
                            aliasInput = aliasInput,
                            isRefreshing = refreshingPeerId == peer.peerId,
                            rowFeedback = peerRowFeedback?.takeIf { it.first == peer.peerId }?.second,
                            isWorking = isWorking,
                            onSelectForPin = { onSelectPeerForPin(peer) },
                            onCancelPin = onCancelPin,
                            onPinInputChange = onPinInputChange,
                            onAliasInputChange = onAliasInputChange,
                            onConfirmPin = { onConfirmPin(peer) },
                            onRefreshKnownPeer = { onRefreshKnownPeer(peer) },
                        )
                    }
                }
            }
        }

        if (partitioned.alreadyPairedPeers.isNotEmpty()) {
            val pairedCount = partitioned.alreadyPairedPeers.size
            FilterChip(
                selected = showAlreadyPaired,
                onClick = onToggleShowAlreadyPaired,
                enabled = !isWorking,
                leadingIcon = {
                    Icon(
                        imageVector = if (showAlreadyPaired) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                label = {
                    Text(
                        text =
                            if (showAlreadyPaired) {
                                "Hide $pairedCount already paired"
                            } else {
                                "Show $pairedCount already paired"
                            },
                        style = MaterialTheme.typography.labelMedium,
                    )
                },
            )
        }
    }
}

@Suppress("LongParameterList")
@Composable
internal fun NearbyPeerCard(
    peer: DiscoveredMdnsPeer,
    existingCredentialName: String?,
    isDuplicateBlocked: Boolean,
    isRepairTarget: Boolean,
    isPinExpanded: Boolean,
    pinInput: String,
    aliasInput: String,
    isRefreshing: Boolean,
    rowFeedback: String?,
    isWorking: Boolean,
    onSelectForPin: () -> Unit,
    onCancelPin: () -> Unit,
    onPinInputChange: (String) -> Unit,
    onAliasInputChange: (String) -> Unit,
    onConfirmPin: () -> Unit,
    onRefreshKnownPeer: () -> Unit,
) {
    val canPairViaPin = !isDuplicateBlocked
    val isCrossCredentialDuplicate = isDuplicateBlocked && isRepairTarget.not() && existingCredentialName != null

    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PairingPeerAvatarBadge(
                    peerId = peer.peerId,
                    displayName = peer.deviceName,
                    size = 40.dp,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = peer.deviceName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (isDuplicateBlocked) {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(6.dp),
                            ) {
                                Text(
                                    text = "Already Paired",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        } else if (isRepairTarget) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(6.dp),
                            ) {
                                Text(
                                    text = "Repair Target",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    if (peer.username.isNotBlank()) {
                        Text(
                            text = "@${peer.username}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = "${peer.peerId.take(12)} • ${peer.vpnEndpoint.ifBlank { peer.lanEndpoint }}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (isCrossCredentialDuplicate && existingCredentialName.isNotBlank()) {
                        Text(
                            text = "Saved as '$existingCredentialName'",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                if (isDuplicateBlocked) {
                    OutlinedButton(
                        onClick = onRefreshKnownPeer,
                        enabled = !isWorking && !isRefreshing,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        if (isRefreshing) {
                            CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 1.8.dp)
                            Spacer(modifier = Modifier.width(5.dp))
                        }
                        Text("Refresh IP", fontSize = 12.sp)
                    }
                } else if (canPairViaPin && !isPinExpanded) {
                    Button(
                        onClick = onSelectForPin,
                        enabled = !isWorking,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(if (isRepairTarget) "Re-pair PIN" else "Pair PIN", fontSize = 12.sp)
                    }
                }
            }

            if (!rowFeedback.isNullOrBlank()) {
                Text(
                    text = rowFeedback,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            AnimatedVisibility(visible = isPinExpanded && canPairViaPin) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .background(
                                MaterialTheme.colorScheme.surfaceContainerLow,
                                RoundedCornerShape(10.dp),
                            ).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { onPinInputChange(it.filter(Char::isDigit).take(6)) },
                        enabled = !isWorking,
                        label = { Text("6-Digit PIN shown on ${peer.deviceName}") },
                        keyboardOptions =
                            KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                                imeAction = ImeAction.Done,
                            ),
                        keyboardActions =
                            KeyboardActions(
                                onDone = {
                                    if (pinInput.length == 6 && !isWorking) {
                                        onConfirmPin()
                                    }
                                },
                            ),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = aliasInput,
                        onValueChange = onAliasInputChange,
                        enabled = !isWorking,
                        label = { Text("Peer Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = onCancelPin,
                            enabled = !isWorking,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Cancel")
                        }
                        Button(
                            onClick = onConfirmPin,
                            enabled = pinInput.length == 6 && !isWorking,
                            modifier = Modifier.weight(1f),
                        ) {
                            if (isWorking) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Pairing...")
                            } else {
                                Text("Connect & Pair")
                            }
                        }
                    }
                }
            }
        }
    }
}
