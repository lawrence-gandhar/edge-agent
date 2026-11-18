package com.personal.edgeagent.di

import com.personal.edgeagent.core.common.DispatcherProvider
import com.personal.edgeagent.core.common.PriorityGate
import com.personal.edgeagent.domain.PermissionStatusSource
import com.personal.edgeagent.domain.resource.ResourceBudgets
import com.personal.edgeagent.domain.voice.AudioSource
import com.personal.edgeagent.domain.voice.SpeechToText
import com.personal.edgeagent.domain.voice.VoiceAssetManagement
import com.personal.edgeagent.domain.voice.VoiceAssetStore
import com.personal.edgeagent.domain.voice.VoiceSessionController
import com.personal.edgeagent.remote.LiveSettings
import com.personal.edgeagent.remote.ModePreconditions
import com.personal.edgeagent.remote.ModeSpeechToText
import com.personal.edgeagent.voice.AndroidAudioSource
import com.personal.edgeagent.voice.SpeechModelLoader
import com.personal.edgeagent.voice.SpeechPreconditions
import com.personal.edgeagent.voice.runtime.DictationSession
import com.personal.edgeagent.voice.runtime.IdleResource
import com.personal.edgeagent.voice.runtime.LoadedVoice
import com.personal.edgeagent.voice.runtime.ReplySpeaker
import com.personal.edgeagent.voice.runtime.StreamingRecognizer
import com.personal.edgeagent.voice.runtime.StreamingSpeechToText
import com.personal.edgeagent.voice.runtime.VoiceLimits
import com.personal.edgeagent.voice.runtime.VoicePreconditions
import com.personal.edgeagent.voice.runtime.VoiceResourceGuard
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import javax.inject.Qualifier
import javax.inject.Singleton

private const val SPEECH_MODEL_IDLE_MILLIS = 120_000L

/** The one gate speech recognition runs through, so voice obeys the resource budget like the language model does. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class VoiceInference

/** Push-to-talk: the microphone, the speech model, the guard that follows the budget, and the session on top. */
@Module
@InstallIn(SingletonComponent::class)
object SpeechModule {
    @Provides
    @Singleton
    @VoiceInference
    fun voiceGate(): PriorityGate = PriorityGate(1)

    @Provides
    @Singleton
    fun voiceLimits(): VoiceLimits = VoiceLimits()

    @Provides
    @Singleton
    fun audioSource(dispatchers: DispatcherProvider): AudioSource = AndroidAudioSource(dispatchers)

    @Provides
    @Singleton
    fun speechModel(
        store: VoiceAssetStore,
        management: VoiceAssetManagement,
        limits: VoiceLimits,
        dispatchers: DispatcherProvider,
        @ApplicationScope scope: CoroutineScope,
    ): IdleResource<StreamingRecognizer> {
        val loader = SpeechModelLoader(store, management, limits, dispatchers)
        return IdleResource({ loader.load() }, { it.close() }, SPEECH_MODEL_IDLE_MILLIS, scope)
    }

    @Provides
    @Singleton
    fun speechToText(
        model: IdleResource<StreamingRecognizer>,
        dispatchers: DispatcherProvider,
        @RemoteSpeech remote: SpeechToText,
        live: LiveSettings,
    ): SpeechToText = ModeSpeechToText(StreamingSpeechToText(model, dispatchers.default), remote) { live.mode }

    @Provides
    @Singleton
    fun voiceGuard(
        budgets: ResourceBudgets,
        @VoiceInference gate: PriorityGate,
        model: IdleResource<StreamingRecognizer>,
        voice: IdleResource<LoadedVoice>,
        @ApplicationScope scope: CoroutineScope,
    ): VoiceResourceGuard = VoiceResourceGuard(budgets, gate, { model.unload(); voice.unload() }, scope)

    @Provides
    fun voicePreconditions(
        permissions: PermissionStatusSource,
        store: VoiceAssetStore,
        live: LiveSettings,
    ): VoicePreconditions = ModePreconditions(SpeechPreconditions(permissions, store), permissions) { live.mode }

    @Provides
    @Singleton
    fun voiceSession(
        source: AudioSource,
        speech: SpeechToText,
        preconditions: VoicePreconditions,
        guard: VoiceResourceGuard,
        @VoiceInference gate: PriorityGate,
        limits: VoiceLimits,
        @ApplicationScope scope: CoroutineScope,
        speaker: ReplySpeaker,
    ): VoiceSessionController = DictationSession(source, speech, preconditions, guard, gate, limits, scope, speaker)
}
