package dev.zophop.ui.p2p

import dev.zophop.core.ui.components.P2pListenerBannerModel
import dev.zophop.core.ui.components.P2pListenerBannerState
import dev.zophop.p2p.P2pListenerState
import dev.zophop.p2p.P2pServerStatus

internal fun P2pServerStatus.toBannerModel(isBusy: Boolean = false): P2pListenerBannerModel =
    P2pListenerBannerModel(
        state =
            when (listenerState) {
                P2pListenerState.ACTIVE -> P2pListenerBannerState.ACTIVE
                P2pListenerState.TEMPORARY_PAIRING -> P2pListenerBannerState.TEMPORARY_PAIRING
                P2pListenerState.DISABLED -> P2pListenerBannerState.DISABLED
                P2pListenerState.PORT_CONFLICT -> P2pListenerBannerState.PORT_CONFLICT
                P2pListenerState.ERROR -> P2pListenerBannerState.ERROR
            },
        port = port,
        errorMessage = lastError,
        relayConnected = relayConnected,
        isAdvertising = isAdvertising,
        advertisingError = advertisingError,
        suggestedFreePort = suggestedFreePort,
        isBusy = isBusy,
    )
