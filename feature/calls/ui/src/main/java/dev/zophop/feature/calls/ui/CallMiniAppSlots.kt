package dev.zophop.feature.calls.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import dev.zophop.feature.calls.domain.CallSessionState

/**
 * In-call toolbar action contributed by a mini app (e.g., "Share from Immich", "Record Call").
 */
interface CallToolbarActionPlugin {
    val id: String
    val appId: String
    val label: String
    val priority: Int
        get() = 0

    fun isVisible(state: CallSessionState): Boolean = true

    @Composable
    fun ActionButton(
        state: CallSessionState,
        modifier: Modifier,
    )
}

/**
 * Live overlay HUD slot rendered on top of `CallScreen` / `VideoCallScreenUi`
 * (e.g., Audio Call Analyser captions/waveforms, active filter picker).
 */
interface CallOverlaySlot {
    val id: String
    val appId: String
    val priority: Int
        get() = 0

    fun isVisible(state: CallSessionState): Boolean = true

    @Composable
    fun OverlayContent(
        state: CallSessionState,
        modifier: Modifier,
    )
}

@Stable
object CallMiniAppUiRegistry {
    @Volatile
    private var toolbarActions: List<CallToolbarActionPlugin> = emptyList()

    @Volatile
    private var overlaySlots: List<CallOverlaySlot> = emptyList()

    fun registerToolbarAction(action: CallToolbarActionPlugin) {
        toolbarActions =
            (toolbarActions.filterNot { it.id == action.id } + action)
                .sortedByDescending { it.priority }
    }

    fun unregisterToolbarAction(id: String) {
        toolbarActions = toolbarActions.filterNot { it.id == id }
    }

    fun toolbarActionsFor(state: CallSessionState): List<CallToolbarActionPlugin> =
        toolbarActions.filter { it.isVisible(state) }

    fun registerOverlaySlot(slot: CallOverlaySlot) {
        overlaySlots =
            (overlaySlots.filterNot { it.id == slot.id } + slot)
                .sortedByDescending { it.priority }
    }

    fun unregisterOverlaySlot(id: String) {
        overlaySlots = overlaySlots.filterNot { it.id == id }
    }

    fun overlaySlotsFor(state: CallSessionState): List<CallOverlaySlot> =
        overlaySlots.filter { it.isVisible(state) }

    fun clearAll() {
        toolbarActions = emptyList()
        overlaySlots = emptyList()
    }
}
