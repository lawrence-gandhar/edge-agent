package com.personal.edgeagent.voice.runtime

import com.personal.edgeagent.domain.voice.PcmFormat
import com.personal.edgeagent.domain.voice.WakeWordDetector
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

private const val PCM_16_FULL_SCALE = 32768f

/** One stream of audio being watched for the wake phrase, as a keyword engine sees it. Closed when listening ends. */
interface KeywordStream : AutoCloseable {
    fun accept(samples: FloatArray, sampleRateHz: Int)
    fun isReady(): Boolean
    fun decode()

    /** True when the phrase was just heard; the engine's own state is reset so the next hit needs new speech. */
    fun heard(): Boolean
}

/** A loaded wake word model. */
interface KeywordEngine : AutoCloseable {
    fun createStream(): KeywordStream
}

/**
 * Wake word detection over any streaming keyword engine. Each frame goes straight into the engine and is dropped: no
 * buffer of earlier audio exists here, so what was said before a hit is gone the moment the engine has seen it. The
 * model is borrowed from [engine] for as long as the flow is collected, so it unloads itself when listening stops.
 */
class StreamingWakeWordDetector(
    private val engine: IdleResource<KeywordEngine>,
    private val dispatcher: CoroutineDispatcher,
) : WakeWordDetector {
    override fun hits(audio: Flow<ShortArray>, format: PcmFormat): Flow<Unit> = flow {
        engine.use { model ->
            model.createStream().use { stream ->
                audio.collect { frame ->
                    stream.accept(FloatArray(frame.size) { frame[it] / PCM_16_FULL_SCALE }, format.sampleRateHz)
                    while (stream.isReady()) stream.decode()
                    if (stream.heard()) emit(Unit)
                }
            }
        }
    }.flowOn(dispatcher)
}
