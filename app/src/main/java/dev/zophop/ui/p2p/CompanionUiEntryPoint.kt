package dev.zophop.ui.p2p

import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.zophop.p2p.CompanionHubManager
import dev.zophop.p2p.P2pServiceManager

@EntryPoint
@InstallIn(SingletonComponent::class)
interface CompanionUiEntryPoint {
    fun companionHubManager(): CompanionHubManager

    fun p2pServiceManager(): P2pServiceManager
}
