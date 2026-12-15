package dev.zophop.bridge

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.zophop.feature.location.engine.LiveLocationTransport
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class AppLocationModule {
    @Binds
    @Singleton
    abstract fun bindLiveLocationTransport(impl: AppLiveLocationTransport): LiveLocationTransport
}
