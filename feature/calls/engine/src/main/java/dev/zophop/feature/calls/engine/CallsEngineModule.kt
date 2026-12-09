package dev.zophop.feature.calls.engine

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.zophop.feature.calls.domain.CallMediaEngine
import dev.zophop.feature.calls.domain.CallUiNotifier
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class CallsEngineModule {
    @Binds
    @Singleton
    abstract fun bindCallMediaEngine(impl: WebRtcCallMediaEngine): CallMediaEngine

    @Binds
    @Singleton
    abstract fun bindCallUiNotifier(impl: AndroidCallNotifier): CallUiNotifier
}
