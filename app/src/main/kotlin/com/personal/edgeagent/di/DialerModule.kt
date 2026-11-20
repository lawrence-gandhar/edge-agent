package com.personal.edgeagent.di

import com.personal.edgeagent.core.common.TimeProvider
import com.personal.edgeagent.core.database.CallScriptDao
import com.personal.edgeagent.core.database.CallTranscriptDao
import com.personal.edgeagent.core.database.EdgeAgentDatabase
import com.personal.edgeagent.core.database.RoomScriptStore
import com.personal.edgeagent.core.database.RoomTranscriptStore
import com.personal.edgeagent.core.security.FieldCipher
import com.personal.edgeagent.domain.SettingsRepository
import com.personal.edgeagent.domain.telecom.CallAssistant
import com.personal.edgeagent.domain.telecom.CallController
import com.personal.edgeagent.domain.telecom.ScriptStore
import com.personal.edgeagent.domain.telecom.TranscriptStore
import com.personal.edgeagent.domain.voice.AudioSource
import com.personal.edgeagent.domain.voice.SpeechToText
import com.personal.edgeagent.voice.runtime.DefaultCallAssistant
import com.personal.edgeagent.voice.runtime.ReplySpeaker
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import javax.inject.Singleton

/** The phone app's saved scripts, call transcripts and the assistant that speaks on a call (ADR-056). */
@Module
@InstallIn(SingletonComponent::class)
object DialerModule {
    @Provides
    fun scriptDao(database: EdgeAgentDatabase): CallScriptDao = database.callScriptDao()

    @Provides
    fun transcriptDao(database: EdgeAgentDatabase): CallTranscriptDao = database.callTranscriptDao()

    @Provides
    @Singleton
    fun scriptStore(dao: CallScriptDao, cipher: FieldCipher): ScriptStore = RoomScriptStore(dao, cipher)

    @Provides
    @Singleton
    fun transcriptStore(dao: CallTranscriptDao, cipher: FieldCipher): TranscriptStore =
        RoomTranscriptStore(dao, cipher)

    @Provides
    @Singleton
    @Suppress("LongParameterList") // One provider wires the assistant from the shared voice pieces.
    fun callAssistant(
        controller: CallController,
        scripts: ScriptStore,
        transcripts: TranscriptStore,
        source: AudioSource,
        speech: SpeechToText,
        speaker: ReplySpeaker,
        settings: SettingsRepository,
        time: TimeProvider,
        @ApplicationScope scope: CoroutineScope,
    ): CallAssistant = DefaultCallAssistant(
        controller, scripts, transcripts, source, speech, speaker,
        keepTranscripts = { settings.settings.first().callTranscripts },
        scope = scope,
        clock = { time.now().toEpochMilli() },
    )
}
