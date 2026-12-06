package dev.zophop.domain.engine.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.zophop.data.ChatRepository
import dev.zophop.data.CredentialRepository
import dev.zophop.data.EncryptedSettingsRepository
import dev.zophop.domain.engine.NodeExecutorFactory
import dev.zophop.domain.engine.PreconditionEvaluator
import dev.zophop.domain.engine.WorkflowEngine
import dev.zophop.domain.engine.plugin.ExternalPluginRegistry
import dev.zophop.plugin.api.UrlSecurityValidator
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object EngineModule {
    private fun createEngineHttpClient(
        context: Context,
        timeoutSeconds: Long,
    ): OkHttpClient {
        val allowPrivate = {
            try {
                EncryptedSettingsRepository(context).getSettings().allowInsecureHttp
            } catch (_: Exception) {
                false
            }
        }
        return OkHttpClient
            .Builder()
            .connectTimeout(timeoutSeconds, TimeUnit.SECONDS)
            .readTimeout(timeoutSeconds, TimeUnit.SECONDS)
            .dns(UrlSecurityValidator.createSsrfDns(allowPrivate))
            .addNetworkInterceptor(UrlSecurityValidator.createSsrfNetworkInterceptor(allowPrivate))
            .build()
    }

    @Provides
    @Singleton
    fun provideExternalPluginRegistry(
        @ApplicationContext context: Context,
    ): ExternalPluginRegistry = ExternalPluginRegistry(context)

    @Provides
    @Singleton
    fun providePreconditionEvaluator(
        @ApplicationContext context: Context,
        credentialRepository: CredentialRepository,
        externalPluginRegistry: ExternalPluginRegistry,
    ): PreconditionEvaluator =
        PreconditionEvaluator(
            context = context,
            okHttpClient = createEngineHttpClient(context, timeoutSeconds = 5),
            credentialRepository = credentialRepository,
            externalPluginRegistry = externalPluginRegistry,
        )

    @Provides
    @Singleton
    fun provideNodeExecutorFactory(
        @ApplicationContext context: Context,
        credentialRepository: CredentialRepository,
        externalPluginRegistry: ExternalPluginRegistry,
        chatRepository: ChatRepository,
    ): NodeExecutorFactory =
        NodeExecutorFactory(
            okHttpClient = createEngineHttpClient(context, timeoutSeconds = 10),
            credentialRepository = credentialRepository,
            pluginRegistry = externalPluginRegistry,
            chatRepository = chatRepository,
        )

    @Provides
    @Singleton
    fun provideWorkflowEngine(
        preconditionEvaluator: PreconditionEvaluator,
        credentialRepository: CredentialRepository,
        executorFactory: NodeExecutorFactory,
    ): WorkflowEngine =
        WorkflowEngine(
            preconditionEvaluator = preconditionEvaluator,
            credentialRepository = credentialRepository,
            executorFactory = executorFactory,
        )
}
