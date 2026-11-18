package com.personal.edgeagent.voice.sherpa

import com.k2fsa.sherpa.onnx.EndpointConfig
import com.k2fsa.sherpa.onnx.EndpointRule
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.personal.edgeagent.voice.runtime.RecognitionStream
import com.personal.edgeagent.voice.runtime.StreamingRecognizer
import com.personal.edgeagent.voice.runtime.VoiceLimits

private const val MILLIS_PER_SECOND = 1000f
private const val FEATURE_DIM = 80
private const val NO_SPEECH_EXTRA_SECONDS = 1f

/** The one place a speech model is loaded through the engine: a transducer from [SherpaModelLayout]. */
class SherpaStreamingRecognizer private constructor(private val recognizer: OnlineRecognizer) : StreamingRecognizer {
    override fun createStream(): RecognitionStream = SherpaStream(recognizer, recognizer.createStream())

    override fun close() = recognizer.release()

    companion object {
        /**
         * Loads the model. A missing native library or a model the engine refuses becomes an [IllegalStateException] or
         * [IllegalArgumentException] that the session reports as an engine failure, never a crash.
         */
        fun load(layout: SherpaModelLayout, limits: VoiceLimits, threads: Int): SherpaStreamingRecognizer = try {
            SherpaStreamingRecognizer(OnlineRecognizer(config = configOf(layout, limits, threads)))
        } catch (missing: UnsatisfiedLinkError) {
            throw IllegalStateException("The speech engine library could not be loaded", missing)
        } catch (initialisation: ExceptionInInitializerError) {
            throw IllegalStateException("The speech engine library could not be loaded", initialisation)
        }

        /**
         * The engine ends an utterance itself: after a pause that follows speech, or at the length limit. Its own
         * "nothing was said" rule is set just past the session's no-speech limit, so the session decides first.
         */
        internal fun configOf(layout: SherpaModelLayout, limits: VoiceLimits, threads: Int) = OnlineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = SAMPLE_RATE_HZ, featureDim = FEATURE_DIM),
            modelConfig = OnlineModelConfig(
                transducer = OnlineTransducerModelConfig(
                    encoder = layout.encoder.path,
                    decoder = layout.decoder.path,
                    joiner = layout.joiner.path,
                ),
                tokens = layout.tokens.path,
                numThreads = threads,
                provider = "cpu",
                modelType = layout.modelType,
            ),
            endpointConfig = EndpointConfig(
                rule1 = EndpointRule(false, noSpeechSeconds(limits) + NO_SPEECH_EXTRA_SECONDS, 0f),
                rule2 = EndpointRule(true, limits.endOfSpeechSilenceMillis / MILLIS_PER_SECOND, 0f),
                rule3 = EndpointRule(false, 0f, limits.maxUtteranceMillis / MILLIS_PER_SECOND),
            ),
            enableEndpoint = true,
            decodingMethod = layout.decodingMethod,
        )

        private fun noSpeechSeconds(limits: VoiceLimits) = limits.noSpeechTimeoutMillis / MILLIS_PER_SECOND

        private const val SAMPLE_RATE_HZ = 16_000
    }
}

private class SherpaStream(
    private val recognizer: OnlineRecognizer,
    private val stream: OnlineStream,
) : RecognitionStream {
    override fun accept(samples: FloatArray, sampleRateHz: Int) = stream.acceptWaveform(samples, sampleRateHz)

    override fun isReady(): Boolean = recognizer.isReady(stream)

    override fun decode() = recognizer.decode(stream)

    override fun text(): String = recognizer.getResult(stream).text

    override fun isEndpoint(): Boolean = recognizer.isEndpoint(stream)

    override fun finish() = stream.inputFinished()

    override fun close() = stream.release()
}
