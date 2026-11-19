package com.personal.edgeagent.remote

import com.personal.edgeagent.domain.AppPermission
import com.personal.edgeagent.domain.PermissionStatus
import com.personal.edgeagent.domain.PermissionStatusSource
import com.personal.edgeagent.domain.inference.InferenceMode
import com.personal.edgeagent.domain.models.ModelReadiness
import com.personal.edgeagent.domain.voice.PcmChunk
import com.personal.edgeagent.domain.voice.PcmFormat
import com.personal.edgeagent.domain.voice.SpeechEvent
import com.personal.edgeagent.domain.voice.SpeechSynthesizer
import com.personal.edgeagent.domain.voice.SpeechToText
import com.personal.edgeagent.domain.voice.VoiceError
import com.personal.edgeagent.voice.runtime.VoicePreconditions
import kotlinx.coroutines.flow.Flow

/*
 * One mode decides for everything: the language model, listening and speaking all follow the same switch, read at the
 * moment of each use, so they can never disagree and a switch takes effect on the next request (ADR-050).
 */

class ModeSpeechToText(
    private val local: SpeechToText,
    private val remote: SpeechToText,
    private val mode: () -> InferenceMode,
) : SpeechToText {
    override fun transcribe(audio: Flow<ShortArray>, format: PcmFormat): Flow<SpeechEvent> =
        (if (mode() == InferenceMode.REMOTE) remote else local).transcribe(audio, format)

    override suspend fun prepare() = (if (mode() == InferenceMode.REMOTE) remote else local).prepare()
}

class ModeSpeechSynthesizer(
    private val local: SpeechSynthesizer,
    private val remote: SpeechSynthesizer,
    private val mode: () -> InferenceMode,
) : SpeechSynthesizer {
    override fun synthesize(text: String): Flow<PcmChunk> =
        (if (mode() == InferenceMode.REMOTE) remote else local).synthesize(text)
}

/** On the server nothing is imported to the phone, so listening needs only the microphone permission. */
class ModePreconditions(
    private val local: VoicePreconditions,
    private val permissions: PermissionStatusSource,
    private val mode: () -> InferenceMode,
) : VoicePreconditions {
    override suspend fun check(): VoiceError? = when {
        mode() == InferenceMode.LOCAL -> local.check()
        permissions.read()[AppPermission.RECORD_AUDIO] != PermissionStatus.GRANTED -> VoiceError.PERMISSION_DENIED
        else -> null
    }
}

/** On the server there is no model to load on the phone, so the request may go straight ahead. */
class ModeReadiness(private val local: ModelReadiness, private val mode: () -> InferenceMode) : ModelReadiness {
    override suspend fun ensureReady(): String? = if (mode() == InferenceMode.REMOTE) null else local.ensureReady()
}
