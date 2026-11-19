package com.personal.edgeagent.voice.runtime

import com.personal.edgeagent.domain.voice.PcmFormat
import com.personal.edgeagent.domain.voice.SpeechEvent
import com.personal.edgeagent.domain.voice.SpeechToText
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.transformWhile

private const val PCM_16_FULL_SCALE = 32768f

/**
 * Silence fed before the first sample and after the last. A streaming model needs a little left context to start
 * and a little right context to finish its last word: measured with the shipped model, speech that starts at the
 * first sample lost its first words, and the last word was cut short. The model copes with about half a second to a
 * second and a half of silence before speech, so the pad is half a second: with the person's own pause before they
 * speak that stays in that range. Both pads are fed faster than real time and add a fraction of a second.
 */
private const val LEAD_IN_SECONDS = 0.5
private const val TAIL_SECONDS = 0.5

/** One utterance being recognised, as a streaming engine sees it. Closed when the session ends. */
interface RecognitionStream : AutoCloseable {
    fun accept(samples: FloatArray, sampleRateHz: Int)
    fun isReady(): Boolean
    fun decode()
    fun text(): String

    /** True when the engine decided the speaker stopped (a pause after speech). */
    fun isEndpoint(): Boolean

    /** Tells the engine no more audio is coming, so it can finish what it has. */
    fun finish()
}

/** A loaded speech model that can recognise one utterance at a time per stream. */
interface StreamingRecognizer : AutoCloseable {
    fun createStream(): RecognitionStream
}

/**
 * Speech to text over any streaming engine. Audio frames go in; the best guess so far comes out as it changes, then
 * the finished text. The engine decides where the utterance ends; if the audio ends first, what it has is the result.
 * The model is borrowed from [recognizer] for the length of one session, so it can unload itself when idle.
 */
class StreamingSpeechToText(
    private val recognizer: IdleResource<StreamingRecognizer>,
    private val dispatcher: CoroutineDispatcher,
) : SpeechToText {
    /** Loads the model now and keeps it for the idle period, so a session's no-speech clock never times a load. */
    override suspend fun prepare() = recognizer.use { }

    override fun transcribe(audio: Flow<ShortArray>, format: PcmFormat): Flow<SpeechEvent> = flow {
        recognizer.use { engine ->
            engine.createStream().use { stream ->
                val utterance = Utterance(stream, format.sampleRateHz)
                audio.transformWhile { frame ->
                    utterance.onFrame(frame).forEach { emit(it) }
                    !utterance.finished
                }.collect { emit(it) }
                utterance.onAudioEnd().forEach { emit(it) }
            }
        }
    }.flowOn(dispatcher)

    /** The recognising of one utterance, free of coroutines so it can be tested step by step. */
    private class Utterance(private val stream: RecognitionStream, private val sampleRateHz: Int) {
        var finished = false
            private set
        private var lastPartial = ""

        init {
            feedSilence(LEAD_IN_SECONDS)
        }

        fun onFrame(frame: ShortArray): List<SpeechEvent> {
            stream.accept(FloatArray(frame.size) { frame[it] / PCM_16_FULL_SCALE }, sampleRateHz)
            drain()
            val text = stream.text().trim()
            return when {
                stream.isEndpoint() -> conclude(text)
                text.isNotEmpty() && text != lastPartial -> listOf(SpeechEvent.Partial(text.also { lastPartial = it }))
                else -> emptyList()
            }
        }

        /** The audio stopped before the engine saw an endpoint: what has been heard is the result. */
        fun onAudioEnd(): List<SpeechEvent> {
            if (finished) return emptyList()
            feedSilence(TAIL_SECONDS)
            stream.finish()
            drain()
            return conclude(stream.text().trim())
        }

        private fun conclude(text: String): List<SpeechEvent> {
            finished = true
            return if (text.isEmpty()) emptyList() else listOf(SpeechEvent.Final(text))
        }

        private fun feedSilence(seconds: Double) {
            stream.accept(FloatArray((seconds * sampleRateHz).toInt()), sampleRateHz)
            drain()
        }

        private fun drain() {
            while (stream.isReady()) stream.decode()
        }
    }
}
