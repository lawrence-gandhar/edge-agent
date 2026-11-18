package com.personal.edgeagent.di

import android.content.Context
import com.personal.edgeagent.core.common.DispatcherProvider
import com.personal.edgeagent.domain.PermissionStatusSource
import com.personal.edgeagent.domain.SettingsRepository
import com.personal.edgeagent.domain.resource.ResourceBudgets
import com.personal.edgeagent.domain.voice.AudioSource
import com.personal.edgeagent.domain.voice.VoiceAssetManagement
import com.personal.edgeagent.domain.voice.VoiceAssetStore
import com.personal.edgeagent.domain.voice.VoiceSessionController
import com.personal.edgeagent.domain.voice.WakeWordController
import com.personal.edgeagent.domain.voice.WakeWordDetector
import com.personal.edgeagent.voice.AndroidHourSource
import com.personal.edgeagent.voice.AppVisibility
import com.personal.edgeagent.voice.HourSource
import com.personal.edgeagent.voice.WakeConditionsSource
import com.personal.edgeagent.voice.WakeHitHandler
import com.personal.edgeagent.voice.WakeStatusBoard
import com.personal.edgeagent.voice.WakeWordAssembly
import com.personal.edgeagent.voice.WakeWordModelLoader
import com.personal.edgeagent.voice.runtime.IdleResource
import com.personal.edgeagent.voice.runtime.KeywordEngine
import com.personal.edgeagent.voice.runtime.StreamingWakeWordDetector
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import javax.inject.Singleton

private const val WAKE_MODEL_IDLE_MILLIS = 30_000L

/** The optional wake word (Phase 16): the model, the detector, and what starts it. Nothing here opens a microphone. */
@Module
@InstallIn(SingletonComponent::class)
object WakeWordModule {
    @Provides
    @Singleton
    fun appVisibility(): AppVisibility = AppVisibility()

    @Provides
    @Singleton
    fun wakeStatusBoard(): WakeStatusBoard = WakeStatusBoard()

    @Provides
    fun wakeWordController(board: WakeStatusBoard): WakeWordController = board

    @Provides
    @Singleton
    fun keywordModel(
        store: VoiceAssetStore,
        management: VoiceAssetManagement,
        dispatchers: DispatcherProvider,
        @ApplicationScope scope: CoroutineScope,
    ): IdleResource<KeywordEngine> {
        val loader = WakeWordModelLoader(store, management, dispatchers)
        return IdleResource({ loader.load() }, { it.close() }, WAKE_MODEL_IDLE_MILLIS, scope)
    }

    @Provides
    fun wakeWordDetector(model: IdleResource<KeywordEngine>, dispatchers: DispatcherProvider): WakeWordDetector =
        StreamingWakeWordDetector(model, dispatchers.default)

    @Provides
    fun hourSource(@ApplicationContext context: Context): HourSource = AndroidHourSource(context)

    @Provides
    fun wakeAssembly(
        @ApplicationContext context: Context,
        source: AudioSource,
        detector: WakeWordDetector,
        settings: SettingsRepository,
        budgets: ResourceBudgets,
        store: VoiceAssetStore,
        permissions: PermissionStatusSource,
        voice: VoiceSessionController,
        hours: HourSource,
        visibility: AppVisibility,
    ): WakeWordAssembly = WakeWordAssembly(
        source,
        detector,
        WakeConditionsSource(settings, budgets, store, permissions, voice, hours),
        WakeHitHandler(context, visibility),
    )
}
