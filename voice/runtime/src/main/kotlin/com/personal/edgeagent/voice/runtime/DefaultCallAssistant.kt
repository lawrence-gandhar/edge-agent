package com.personal.edgeagent.voice.runtime

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.domain.telecom.CallAssistant
import com.personal.edgeagent.domain.telecom.CallController
import com.personal.edgeagent.domain.telecom.CallInfo
import com.personal.edgeagent.domain.telecom.CallState
import com.personal.edgeagent.domain.telecom.SayRequest
import com.personal.edgeagent.domain.telecom.ScriptStore
import com.personal.edgeagent.domain.telecom.TranscriptStore
import com.personal.edgeagent.domain.voice.AudioSource
import com.personal.edgeagent.domain.voice.SpeechToText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Speaks for the person on a call after a typed, spoken or tapped request, and never otherwise (ADR-056). It finds the
 * words (a saved script, or the words given), waits for an outgoing call to connect, and hands the call to [AssistedCall].
 */
class DefaultCallAssistant(
    private val controller: CallController,
    private val scripts: ScriptStore,
    transcripts: TranscriptStore,
    source: AudioSource,
    speech: SpeechToText,
    speaker: ReplySpeaker,
    private val keepTranscripts: suspend () -> Boolean,
    private val scope: CoroutineScope,
    clock: () -> Long,
    limits: CallLimits = CallLimits(),
) : CallAssistant {
    private val session = AssistedCall(controller, source, speech, speaker, transcripts, clock, limits)
    private var job: Job? = null

    override suspend fun assist(callId: String?, request: SayRequest): AppResult<Unit> = when {
        request.isEmpty -> failure(AppError.InvalidArgument("Name a script or give the words"))
        else -> wordsOf(request)?.let { start(callId, it, request.endCallAfter) }
            ?: failure(AppError.InvalidArgument("There is no script named ${request.scriptName}"))
    }

    override fun stop() {
        job?.cancel()
        job = null
    }

    private fun start(callId: String?, words: String, endCall: Boolean): AppResult<Unit> {
        stop()
        job = scope.launch { guarded { begin(callId, words, endCall) } }
        return AppResult.Success(Unit)
    }

    // A named script must exist. Free words that happen to be a script's name ("say Busy") read that script.
    private suspend fun wordsOf(request: SayRequest): String? =
        request.scriptName?.takeIf { it.isNotBlank() }?.let { scripts.findByName(it)?.text }
            ?: request.text?.let { scripts.findByName(it)?.text ?: it }.takeIf { request.scriptName.isNullOrBlank() }

    private suspend fun begin(callId: String?, words: String, endCall: Boolean) {
        val call = callId?.let(::liveCall) ?: session.awaitConnected()
        if (call != null) session.run(call, words, keepTranscripts(), endCall)
    }

    private fun liveCall(id: String): CallInfo? =
        controller.calls.value.firstOrNull { it.id == id && it.state != CallState.DISCONNECTED }

    // A voice or engine that fails leaves the call to the person; it must never end the process.
    private suspend fun guarded(block: suspend () -> Unit) {
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (@Suppress("TooGenericExceptionCaught") ignored: Exception) {
            controller.setSpeaker(false)
        }
    }
}
