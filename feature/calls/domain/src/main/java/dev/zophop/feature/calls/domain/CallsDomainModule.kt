package dev.zophop.feature.calls.domain

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object CallsDomainModule {
    @Provides
    @Singleton
    fun provideCallCoordinator(
        transportBridge: CallTransportBridge,
        mediaEngine: CallMediaEngine,
        uiNotifier: CallUiNotifier,
    ): CallCoordinator =
        CallCoordinator(
            transportBridge = transportBridge,
            mediaEngine = mediaEngine,
            uiNotifier = uiNotifier,
        )
}
