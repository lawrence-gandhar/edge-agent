package com.personal.edgeagent.di

import android.content.Context
import com.personal.edgeagent.core.common.DispatcherProvider
import com.personal.edgeagent.core.common.PriorityGate
import com.personal.edgeagent.core.common.StructuredLogger
import com.personal.edgeagent.core.common.TimeProvider
import com.personal.edgeagent.domain.AppSettings
import com.personal.edgeagent.domain.SettingsRepository
import com.personal.edgeagent.domain.voice.AudioSink
import com.personal.edgeagent.domain.voice.SpeechSynthesizer
import com.personal.edgeagent.domain.voice.VoiceAssetManagement
import com.personal.edgeagent.domain.voice.VoiceAssetStore
import com.personal.edgeagent.remote.LiveSettings
import com.personal.edgeagent.remote.ModeSpeechSynthesizer
import com.personal.edgeagent.voice.AndroidAudioSink
import com.personal.edgeagent.voice.LoggedVoiceTelemetry
import com.personal.edgeagent.voice.VoiceModelLoader
import com.personal.edgeagent.voice.runtime.IdleResource
import com.personal.edgeagent.voice.runtime.LazySpeechSynthesizer
import com.personal.edgeagent.voice.runtime.LoadedVoice
import com.personal.edgeagent.voice.runtime.ReplySpeaker
import com.personal.edgeagent.voice.runtime.SpeechPlayer
import com.personal.edgeagent.voice.runtime.VoiceResourceGuard
import com.personal.edgeagent.voice.runtime.VoiceTelemetry
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Singleton

private const val VOICE_IDLE_MILLIS = 120_000L

/** Spoken replies: the speaker, the voice model (loaded on demand), and the player that reads an answer aloud. */
@Module
@InstallIn(SingletonComponent::class)
object SynthesisModule {
    @Provides
    @Singleton
    fun audioSink(@ApplicationContext context: Context, dispatchers: DispatcherProvider): AudioSink =
        AndroidAudioSink(context, dispatchers)

    @Provides
    @Singleton
    fun voiceTelemetry(logger: StructuredLogger, time: TimeProvider): VoiceTelemetry =
        LoggedVoiceTelemetry(logger, time)

    @Provides
    @Singleton
    fun voice(
        store: VoiceAssetStore,
        management: VoiceAssetManagement,
        settings: SettingsRepository,
        dispatchers: DispatcherProvider,
        @ApplicationScope scope: CoroutineScope,
    ): IdleResource<LoadedVoice> {
        val speed: StateFlow<Int> = settings.settings.map { it.speechSpeedPercent }
            .stateIn(scope, SharingStarted.Eagerly, AppSettings.DEFAULT_SPEED)
        val loader = VoiceModelLoader(store, management, dispatchers) { speed.value }
        return IdleResource({ loader.load() }, { it.close() }, VOICE_IDLE_MILLIS, scope)
    }

    @Provides
    @Singleton
    fun speechSynthesizer(
        voice: IdleResource<LoadedVoice>,
        @RemoteSpeech remote: SpeechSynthesizer,
        live: LiveSettings,
    ): SpeechSynthesizer = ModeSpeechSynthesizer(LazySpeechSynthesizer(voice), remote) { live.mode }

    @Provides
    @Singleton
    fun replySpeaker(
        synthesizer: SpeechSynthesizer,
        sink: AudioSink,
        @VoiceInference gate: PriorityGate,
        guard: VoiceResourceGuard,
        telemetry: VoiceTelemetry,
    ): ReplySpeaker = SpeechPlayer(synthesizer, sink, gate, guard, telemetry)
}
