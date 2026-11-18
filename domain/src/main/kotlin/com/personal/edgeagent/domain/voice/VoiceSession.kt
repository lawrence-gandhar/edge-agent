package com.personal.edgeagent.domain.voice

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** Why a voice session stopped without an answer. Plain reasons only: they never carry what was said. */
enum class VoiceError {
    NO_SPEECH,
    PERMISSION_DENIED,
    MODEL_MISSING,
    ENGINE_FAILURE,
    RESOURCE_LIMIT,
    TIMEOUT,
    AUDIO_UNAVAILABLE,

    /** No voice (text to speech model) is imported, so nothing can be read aloud. */
    VOICE_MODEL_MISSING,
}

/** A voice failure that already knows its reason, so a session can report it instead of a generic engine failure. */
class VoiceException(val error: VoiceError, message: String) : RuntimeException(message)

/** Where a voice session is. Text in a state is shown on screen only; it is never logged (ADR-045). */
sealed interface VoiceState {
    data object Idle : VoiceState
    data class Listening(val partial: String = "") : VoiceState
    data class Transcribing(val text: String = "") : VoiceState
    data class Thinking(val transcript: String) : VoiceState
    data class Speaking(val answer: String) : VoiceState
    data class Error(val error: VoiceError) : VoiceState
}

/** What can happen to a session. */
sealed interface VoiceEvent {
    data object StartRequested : VoiceEvent
    data class PartialHeard(val text: String) : VoiceEvent
    data object SpeechEnded : VoiceEvent
    data class FinalHeard(val text: String) : VoiceEvent
    data class Answered(val text: String) : VoiceEvent

    /** Read this text aloud without listening first (the answer to a request that was run from the text box). */
    data class SpeakRequested(val text: String) : VoiceEvent
    data object SpeakingFinished : VoiceEvent
    data class Failed(val error: VoiceError) : VoiceEvent
    data object CancelRequested : VoiceEvent
}

/**
 * What the screens see of a session. [transcripts] delivers the final text of each session, once, so a screen can put
 * it in a text box (Phase 13) or the supervisor can run it (Phase 14).
 */
interface VoiceSessionController {
    val state: StateFlow<VoiceState>
    val transcripts: Flow<String>
    fun start()

    /** Reads [text] aloud. Ignored while listening. Cancel (or starting to listen) stops it at once. */
    fun speak(text: String)
    fun cancel()
}

/**
 * The only place that decides how a voice session moves. Pure: the same state and event always give the same state, and
 * an event that makes no sense in a state leaves it unchanged. Everything with a side effect (opening the microphone,
 * calling the supervisor) is done by the orchestrator in reaction to the state.
 */
object VoiceReducer {
    fun reduce(state: VoiceState, event: VoiceEvent): VoiceState = when (event) {
        VoiceEvent.CancelRequested -> VoiceState.Idle
        is VoiceEvent.Failed -> if (state is VoiceState.Idle) state else VoiceState.Error(event.error)
        else -> advance(state, event)
    }

    private fun advance(state: VoiceState, event: VoiceEvent): VoiceState = when (state) {
        VoiceState.Idle, is VoiceState.Error -> fromRest(state, event)
        is VoiceState.Listening -> fromListening(state, event)
        is VoiceState.Transcribing -> fromTranscribing(state, event)
        is VoiceState.Thinking -> fromThinking(state, event)
        is VoiceState.Speaking -> fromSpeaking(state, event)
    }

    private fun fromThinking(state: VoiceState.Thinking, event: VoiceEvent): VoiceState =
        if (event is VoiceEvent.Answered) speakOrIdle(event.text) else state

    private fun fromSpeaking(state: VoiceState.Speaking, event: VoiceEvent): VoiceState =
        if (event == VoiceEvent.SpeakingFinished) VoiceState.Idle else state

    private fun fromRest(state: VoiceState, event: VoiceEvent): VoiceState = when (event) {
        VoiceEvent.StartRequested -> VoiceState.Listening()
        is VoiceEvent.SpeakRequested -> speakOrIdle(event.text)
        else -> state
    }

    private fun fromListening(state: VoiceState.Listening, event: VoiceEvent): VoiceState = when (event) {
        is VoiceEvent.PartialHeard -> VoiceState.Listening(event.text)
        VoiceEvent.SpeechEnded -> VoiceState.Transcribing(state.partial)
        is VoiceEvent.FinalHeard -> thinkOrFail(event.text)
        else -> state
    }

    private fun fromTranscribing(state: VoiceState.Transcribing, event: VoiceEvent): VoiceState = when (event) {
        is VoiceEvent.PartialHeard -> VoiceState.Transcribing(event.text)
        is VoiceEvent.FinalHeard -> thinkOrFail(event.text)
        else -> state
    }

    private fun thinkOrFail(text: String): VoiceState =
        if (text.isBlank()) VoiceState.Error(VoiceError.NO_SPEECH) else VoiceState.Thinking(text.trim())

    private fun speakOrIdle(text: String): VoiceState =
        if (text.isBlank()) VoiceState.Idle else VoiceState.Speaking(text)
}
