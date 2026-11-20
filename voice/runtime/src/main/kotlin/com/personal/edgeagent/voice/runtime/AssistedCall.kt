package com.personal.edgeagent.voice.runtime

import com.personal.edgeagent.domain.telecom.CallController
import com.personal.edgeagent.domain.telecom.CallInfo
import com.personal.edgeagent.domain.telecom.CallState
import com.personal.edgeagent.domain.telecom.CallTranscript
import com.personal.edgeagent.domain.telecom.TranscriptStore
import com.personal.edgeagent.domain.telecom.TranscriptTurn
import com.personal.edgeagent.domain.telecom.TurnSpeaker
import com.personal.edgeagent.domain.voice.AudioSource
import com.personal.edgeagent.domain.voice.SpeechEvent
import com.personal.edgeagent.domain.voice.SpeechToText
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

const val CALL_NOTICE = "This call is being handled by an assistant and may be transcribed."

/** The bounds of one assisted call, so a session always ends. */
data class CallLimits(
    /** How long to listen for the other person after the words are said, and between their sentences. */
    val replyWindowMillis: Long = 8_000,
    /** How long a "call X and say ..." request waits for the call to connect. */
    val connectWaitMillis: Long = 120_000,
)

/**
 * One call being spoken for (speakerphone bridge, ADR-056): the speaker is switched on, the words are played aloud and
 * the microphone then hears the other person. It never listens while it speaks (the echo guard), keeps text only and
 * never audio, and saves what was said even when the call ends in the middle.
 */
internal class AssistedCall(
    private val controller: CallController,
    private val source: AudioSource,
    private val speech: SpeechToText,
    private val speaker: ReplySpeaker,
    private val transcripts: TranscriptStore,
    private val clock: () -> Long,
    private val limits: CallLimits,
) {
    suspend fun run(call: CallInfo, words: String, keep: Boolean, endCall: Boolean) {
        val turns = mutableListOf<TranscriptTurn>()
        val startedAt = clock()
        try {
            controller.setSpeaker(true)
            if (keep) say(CALL_NOTICE, turns)
            say(words, turns)
            if (keep) listen(call.id, turns)
            if (endCall) controller.hangUp(call.id)
        } finally {
            withContext(NonCancellable) { saveIfKept(keep, call, startedAt, turns) }
        }
    }

    /** An outgoing call: the first call that becomes active after the request was made. */
    suspend fun awaitConnected(): CallInfo? {
        val before = controller.calls.value.filter { it.state == CallState.ACTIVE }.map { it.id }.toSet()
        return withTimeoutOrNull(limits.connectWaitMillis) {
            controller.calls.first { calls -> calls.any { it.state == CallState.ACTIVE && it.id !in before } }
                .first { it.state == CallState.ACTIVE && it.id !in before }
        }
    }

    private suspend fun say(text: String, turns: MutableList<TranscriptTurn>) {
        speaker.say(text)
        turns += TranscriptTurn(TurnSpeaker.ASSISTANT, text, clock())
    }

    /** Listens one reply at a time until nobody speaks for a window or the call ends. */
    private suspend fun listen(callId: String, turns: MutableList<TranscriptTurn>) {
        speech.prepare()
        while (isLive(callId) && hearOne(turns)) Unit
    }

    private fun isLive(callId: String): Boolean =
        controller.calls.value.any { it.id == callId && it.state != CallState.DISCONNECTED }

    private suspend fun hearOne(turns: MutableList<TranscriptTurn>): Boolean {
        val heard = withTimeoutOrNull(limits.replyWindowMillis) {
            speech.transcribe(source.frames(), source.format).first { it !is SpeechEvent.Partial }
        }
        val text = (heard as? SpeechEvent.Final)?.text?.trim().orEmpty()
        if (text.isNotEmpty()) turns += TranscriptTurn(TurnSpeaker.OTHER, text, clock())
        return text.isNotEmpty()
    }

    private suspend fun saveIfKept(keep: Boolean, call: CallInfo, startedAt: Long, turns: List<TranscriptTurn>) {
        if (keep && turns.isNotEmpty()) {
            transcripts.save(CallTranscript("call-$startedAt", call.number, startedAt, turns.toList()))
        }
    }
}
