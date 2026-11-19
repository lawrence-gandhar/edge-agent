package com.personal.edgeagent.voice.runtime

import com.personal.edgeagent.core.common.PriorityGate
import com.personal.edgeagent.domain.voice.AudioSource
import com.personal.edgeagent.domain.voice.SpeechEvent
import com.personal.edgeagent.domain.voice.SpeechToText
import com.personal.edgeagent.domain.voice.VoiceError
import com.personal.edgeagent.domain.voice.VoiceEvent
import com.personal.edgeagent.domain.voice.VoiceException
import com.personal.edgeagent.domain.voice.VoiceReducer
import com.personal.edgeagent.domain.voice.VoiceSessionController
import com.personal.edgeagent.domain.voice.VoiceState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.ChannelResult
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Says whether listening may start: the microphone is allowed and a speech model is installed and intact. */
fun interface VoicePreconditions {
    suspend fun check(): VoiceError?
}

/**
 * One push-to-talk session: open the microphone, turn what is said into text, stop at the end of the utterance (or at
 * a limit, or when cancelled), and hand the final text to whoever collects [transcripts] (a screen puts it in the text
 * box or runs it). It also reads an answer aloud through [speaker]. The microphone is open only while listening, and
 * speech and listening never overlap: starting one ends the other.
 */
class DictationSession(
    private val source: AudioSource,
    private val speech: SpeechToText,
    private val preconditions: VoicePreconditions,
    private val guard: VoiceResourceGuard,
    private val gate: PriorityGate,
    private val limits: VoiceLimits,
    private val scope: CoroutineScope,
    private val speaker: ReplySpeaker = ReplySpeaker { },
) : VoiceSessionController {
    private val mutableState = MutableStateFlow<VoiceState>(VoiceState.Idle)
    private val finals = MutableSharedFlow<String>(extraBufferCapacity = 1)
    private var job: Job? = null

    override val state: StateFlow<VoiceState> get() = mutableState
    override val transcripts: Flow<String> get() = finals

    override fun start() {
        if (mutableState.value is VoiceState.Speaking) cancel()
        if (job?.isActive == true) return
        apply(VoiceEvent.StartRequested)
        job = scope.launch { run() }
    }

    override fun speak(text: String) {
        val busy = mutableState.value.let { it is VoiceState.Listening || it is VoiceState.Transcribing }
        if (busy || text.isBlank()) return
        job?.cancel()
        apply(VoiceEvent.SpeakRequested(text))
        job = scope.launch { say(text) }
    }

    override fun cancel() {
        job?.cancel()
        apply(VoiceEvent.CancelRequested)
    }

    private suspend fun say(text: String) {
        try {
            speaker.say(text)
            apply(VoiceEvent.SpeakingFinished)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (@Suppress("TooGenericExceptionCaught") failure: Exception) {
            apply(VoiceEvent.Failed(reasonOf(failure)))
        }
    }

    private fun apply(event: VoiceEvent) = mutableState.update { VoiceReducer.reduce(it, event) }

    private suspend fun run() {
        val refusal = guard.refusal() ?: preconditions.check()
        if (refusal != null) return apply(VoiceEvent.Failed(refusal))
        try {
            speech.prepare()
            gate.run { listen() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (@Suppress("TooGenericExceptionCaught") failure: Exception) {
            apply(VoiceEvent.Failed(reasonOf(failure)))
        }
    }

    /** Waits a short time for the first words, then for the rest, each against its own limit. */
    private suspend fun listen() = coroutineScope {
        val events = speech.transcribe(source.frames(), source.format).produceIn(this)
        try {
            val first = withTimeoutOrNull(limits.noSpeechTimeoutMillis) { events.receiveCatching() }
            if (first == null) {
                apply(VoiceEvent.Failed(VoiceError.NO_SPEECH))
            } else if (withTimeoutOrNull(limits.maxUtteranceMillis) { consume(first, events) } == null) {
                apply(VoiceEvent.Failed(VoiceError.TIMEOUT))
            }
        } finally {
            events.cancel()
        }
    }

    private suspend fun consume(first: Heard, events: ReceiveChannel<SpeechEvent>): Boolean {
        var result = first
        var lastPartial = ""
        var done = false
        while (!done) {
            val event = result.getOrNull()
            when {
                event is SpeechEvent.Final -> done = conclude(event.text)
                event is SpeechEvent.Failed -> done = failed(event.error)
                event is SpeechEvent.Partial -> lastPartial = event.text.also { apply(VoiceEvent.PartialHeard(it)) }
                result.isClosed -> done = endOfAudio(result, lastPartial)
            }
            if (!done) result = events.receiveCatching()
        }
        return true
    }

    private fun failed(error: VoiceError): Boolean = true.also { apply(VoiceEvent.Failed(error)) }

    /** The engine stopped without a final text: that is a failure if it threw, otherwise what was heard last. */
    private suspend fun endOfAudio(result: Heard, lastPartial: String): Boolean =
        result.exceptionOrNull()?.let { failed(reasonOf(it)) } ?: conclude(lastPartial)

    private suspend fun conclude(text: String): Boolean {
        apply(VoiceEvent.FinalHeard(text))
        val thinking = mutableState.value as? VoiceState.Thinking
        if (thinking != null) {
            finals.emit(thinking.transcript)
            // Nothing is spoken back in this phase: a blank answer returns the session to Idle (see VoiceReducer).
            apply(VoiceEvent.Answered(""))
        }
        return true
    }
}

private fun reasonOf(failure: Throwable): VoiceError =
    (failure as? VoiceException)?.error ?: VoiceError.ENGINE_FAILURE

/** What a channel of recognition events gave: an event, or the news that it closed (maybe with an error). */
private typealias Heard = ChannelResult<SpeechEvent>
