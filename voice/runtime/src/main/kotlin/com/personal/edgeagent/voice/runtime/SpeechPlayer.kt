package com.personal.edgeagent.voice.runtime

import com.personal.edgeagent.core.common.PriorityGate
import com.personal.edgeagent.domain.voice.AudioSink
import com.personal.edgeagent.domain.voice.SpeechSynthesizer
import com.personal.edgeagent.domain.voice.VoiceException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.flatMapConcat
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Reads a text aloud and returns when it has been heard (or fails). Cancelling the caller stops the speech at once. */
fun interface ReplySpeaker {
    suspend fun say(text: String)
}

/** Where timings go. Only stage names and durations: never what was said (ADR-045). */
fun interface VoiceTelemetry {
    suspend fun record(stage: String, millis: Long)

    companion object {
        val None = VoiceTelemetry { _, _ -> }
    }
}

private const val CHUNKS_AHEAD = 8

/**
 * Says an answer sentence by sentence: the next sentence is synthesised while the current one plays, so speech starts
 * after the first sentence and not after the whole answer. The speaker is released when the text ends, fails or the
 * caller is cancelled.
 */
class SpeechPlayer(
    private val synthesizer: SpeechSynthesizer,
    private val sink: AudioSink,
    private val gate: PriorityGate,
    private val guard: VoiceResourceGuard,
    private val telemetry: VoiceTelemetry = VoiceTelemetry.None,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) : ReplySpeaker {
    override suspend fun say(text: String) {
        val sentences = SpokenText.sentences(text)
        if (sentences.isEmpty()) return
        guard.refusal()?.let { throw VoiceException(it, "The phone cannot speak right now") }
        val started = nowMillis()
        gate.run { speak(sentences, started) }
        telemetry.record("tts.total", nowMillis() - started)
    }

    /**
     * Plays the sentences. The speaker is cut by a watcher that reacts to cancellation or failure the moment it
     * happens: the engine may be in the middle of a sentence (it cannot be interrupted before that sentence is made),
     * and waiting for it would leave the old answer playing after the person said stop.
     */
    private suspend fun speak(sentences: List<String>, started: Long) = coroutineScope {
        var heard = false
        val watcher = launch {
            try {
                awaitCancellation()
            } finally {
                if (!heard) withContext(NonCancellable) { sink.stop() }
            }
        }
        play(sentences, started)
        heard = true
        watcher.cancel()
    }

    private suspend fun play(sentences: List<String>, started: Long) {
        var first = true
        sentences.asFlow().flatMapConcat(synthesizer::synthesize).buffer(CHUNKS_AHEAD).collect { chunk ->
            if (first) telemetry.record("tts.first_audio", nowMillis() - started)
            first = false
            sink.play(chunk)
        }
        sink.finish()
    }
}
