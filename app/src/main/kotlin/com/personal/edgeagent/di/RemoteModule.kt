package com.personal.edgeagent.di

import com.personal.edgeagent.ai.runtime.ModelManager
import com.personal.edgeagent.core.common.DispatcherProvider
import com.personal.edgeagent.core.common.TimeProvider
import com.personal.edgeagent.domain.SettingsRepository
import com.personal.edgeagent.domain.inference.InferenceModeController
import com.personal.edgeagent.remote.DefaultInferenceModeController
import com.personal.edgeagent.remote.LiveSettings
import com.personal.edgeagent.remote.asConfigSource
import com.personal.edgeagent.remote.ollama.OllamaLlmProvider
import com.personal.edgeagent.remote.ollama.RemoteConfigSource
import com.personal.edgeagent.remote.ollama.RemoteHealthCheck
import com.personal.edgeagent.remote.ollama.RemoteHttp
import com.personal.edgeagent.remote.ollama.RemoteSpeechSynthesizer
import com.personal.edgeagent.remote.ollama.RemoteSpeechToText
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import javax.inject.Qualifier
import javax.inject.Singleton

/** Marks the speech implementations that talk to the person's own server, as opposed to the on-device ones. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class RemoteSpeech

/**
 * Server mode (ADR-050): the person's own Ollama and speech server. Nothing here connects until the person has
 * switched to Server mode and agreed; the on-device path stays the default.
 */
@Module
@InstallIn(SingletonComponent::class)
object RemoteModule {
    @Provides
    @Singleton
    fun remoteHttp(dispatchers: DispatcherProvider): RemoteHttp = RemoteHttp(io = dispatchers.io)

    @Provides
    @Singleton
    fun liveSettings(settings: SettingsRepository, @ApplicationScope scope: CoroutineScope): LiveSettings =
        LiveSettings(settings, scope)

    @Provides
    @Singleton
    fun remoteConfig(live: LiveSettings): RemoteConfigSource = live.asConfigSource()

    @Provides
    @Singleton
    fun ollamaProvider(http: RemoteHttp, config: RemoteConfigSource, time: TimeProvider): OllamaLlmProvider =
        OllamaLlmProvider(http, config, time)

    @Provides
    @Singleton
    @RemoteSpeech
    fun remoteStt(http: RemoteHttp, config: RemoteConfigSource): com.personal.edgeagent.domain.voice.SpeechToText =
        RemoteSpeechToText(http, config)

    @Provides
    @Singleton
    @RemoteSpeech
    fun remoteTts(http: RemoteHttp, config: RemoteConfigSource): com.personal.edgeagent.domain.voice.SpeechSynthesizer =
        RemoteSpeechSynthesizer(http, config)

    @Provides
    @Singleton
    fun healthCheck(http: RemoteHttp): RemoteHealthCheck = RemoteHealthCheck(http)

    @Provides
    @Singleton
    fun modeController(
        settings: SettingsRepository,
        live: LiveSettings,
        manager: ModelManager,
        checker: RemoteHealthCheck,
        @ApplicationScope scope: CoroutineScope,
    ): InferenceModeController = DefaultInferenceModeController(settings, live, manager, checker, scope)
}
