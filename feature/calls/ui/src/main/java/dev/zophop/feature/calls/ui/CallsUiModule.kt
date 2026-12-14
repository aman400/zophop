package dev.zophop.feature.calls.ui

import android.content.Context
import android.content.Intent
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.zophop.feature.calls.engine.CallScreenLauncher
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object CallsUiModule {
    @Provides
    @Singleton
    fun provideCallScreenLauncher(): CallScreenLauncher =
        object : CallScreenLauncher {
            override fun createLaunchIntent(context: Context): Intent =
                Intent(context, CallActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_NO_USER_ACTION,
                    )
                }

            override fun launchCallScreen(context: Context) {
                context.startActivity(createLaunchIntent(context))
            }
        }
}
