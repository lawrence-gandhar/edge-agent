package com.personal.edgeagent.voice.sherpa

import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import com.personal.edgeagent.domain.voice.PcmChunk
import com.personal.edgeagent.domain.voice.PcmFormat
import com.personal.edgeagent.voice.runtime.LoadedVoice
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive

private const val CONTINUE = 1
private const val STOP = 0

/**
 * What the engine calls with each piece of audio (return [CONTINUE] to go on, [STOP] to end generation). The engine's
 * native code finds the method `invoke(float[])` returning `Integer` by name, which a Kotlin lambda does not have once
 * the build turns it into a synthetic class: this must stay a real class (and R8 keeps it, see proguard-rules.pro).
 */
internal class TtsCallback(private val onSamples: (FloatArray) -> Boolean) : (FloatArray) -> Int {
    override fun invoke(samples: FloatArray): Int = if (onSamples(samples)) CONTINUE else STOP
}

private const val PERCENT = 100f
private const val PCM_16_FULL_SCALE = 32767f

/**
 * The one place a voice is loaded and run through the engine. Audio is handed on in the pieces the engine produces, so
 * playback starts before a sentence is finished; cancelling the collector makes the engine stop at its next piece.
 */
class SherpaSpeechSynthesizer private constructor(
    private val tts: OfflineTts,
    private val speedPercent: () -> Int,
    private val dispatcher: CoroutineDispatcher,
) : LoadedVoice {
    override fun synthesize(text: String): Flow<PcmChunk> = channelFlow {
        val format = PcmFormat(tts.sampleRate())
        var produced = false
        val callback = TtsCallback { samples ->
            (isActive && trySendBlocking(PcmChunk(pcm16(samples), format)).isSuccess).also { produced = produced || it }
        }
        val whole = tts.generateWithCallback(text, SPEAKER_ID, speedPercent() / PERCENT, callback)
        // An engine that does not stream a voice returns the whole sentence at the end instead.
        if (!produced && isActive) send(PcmChunk(pcm16(whole.samples), format))
    }.flowOn(dispatcher)

    override fun close() = tts.release()

    companion object {
        private const val SPEAKER_ID = 0

        /** Loads the voice. A library or voice the engine refuses becomes an exception the session reports. */
        fun load(
            layout: SherpaTtsLayout,
            threads: Int,
            dispatcher: CoroutineDispatcher,
            speedPercent: () -> Int,
        ): SherpaSpeechSynthesizer = try {
            SherpaSpeechSynthesizer(OfflineTts(config = configOf(layout, threads)), speedPercent, dispatcher)
        } catch (missing: UnsatisfiedLinkError) {
            throw IllegalStateException("The speech engine library could not be loaded", missing)
        } catch (initialisation: ExceptionInInitializerError) {
            throw IllegalStateException("The speech engine library could not be loaded", initialisation)
        }

        internal fun configOf(layout: SherpaTtsLayout, threads: Int) = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(
                    model = layout.model.path,
                    tokens = layout.tokens.path,
                    dataDir = layout.phonemeData.path,
                    lexicon = layout.lexicon?.path.orEmpty(),
                ),
                numThreads = threads,
                provider = "cpu",
            ),
        )

        internal fun pcm16(samples: FloatArray): ShortArray =
            ShortArray(samples.size) { (samples[it].coerceIn(-1f, 1f) * PCM_16_FULL_SCALE).toInt().toShort() }
    }
}
