package com.personal.edgeagent.voice.sherpa

import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.personal.edgeagent.voice.runtime.KeywordEngine
import com.personal.edgeagent.voice.runtime.KeywordStream
import java.io.File

private const val KEYWORDS_FILE = "keywords.txt"
private const val FEATURE_DIM = 80
private const val SAMPLE_RATE_HZ = 16_000

/** A wake word model bundle: a small streaming transducer plus the file that spells the phrase in its tokens. */
data class SherpaKeywordLayout(val model: SherpaModelLayout, val keywords: File) {
    companion object {
        /** The layout of the bundle in [folder], or null when a model part or the keywords file is missing. */
        fun resolve(folder: File): SherpaKeywordLayout? {
            val model = SherpaModelLayout.resolve(folder)
            val keywords = File(folder, KEYWORDS_FILE).takeIf { it.isFile }
            return if (model != null && keywords != null) SherpaKeywordLayout(model, keywords) else null
        }
    }
}

/** The one place a wake word model is loaded through the engine. */
class SherpaKeywordEngine private constructor(private val spotter: KeywordSpotter) : KeywordEngine {
    override fun createStream(): KeywordStream = SherpaKeywordStream(spotter, spotter.createStream())

    override fun close() = spotter.release()

    companion object {
        /** A missing native library or a model the engine refuses becomes an exception the runner reports as Failed. */
        fun load(layout: SherpaKeywordLayout, threads: Int): SherpaKeywordEngine = try {
            SherpaKeywordEngine(KeywordSpotter(config = configOf(layout, threads)))
        } catch (missing: UnsatisfiedLinkError) {
            throw IllegalStateException("The speech engine library could not be loaded", missing)
        } catch (initialisation: ExceptionInInitializerError) {
            throw IllegalStateException("The speech engine library could not be loaded", initialisation)
        }

        internal fun configOf(layout: SherpaKeywordLayout, threads: Int) = KeywordSpotterConfig(
            featConfig = FeatureConfig(sampleRate = SAMPLE_RATE_HZ, featureDim = FEATURE_DIM),
            modelConfig = OnlineModelConfig(
                transducer = OnlineTransducerModelConfig(
                    encoder = layout.model.encoder.path,
                    decoder = layout.model.decoder.path,
                    joiner = layout.model.joiner.path,
                ),
                tokens = layout.model.tokens.path,
                numThreads = threads,
                provider = "cpu",
                modelType = layout.model.modelType,
            ),
            keywordsFile = layout.keywords.path,
        )
    }
}

private class SherpaKeywordStream(
    private val spotter: KeywordSpotter,
    private val stream: OnlineStream,
) : KeywordStream {
    override fun accept(samples: FloatArray, sampleRateHz: Int) = stream.acceptWaveform(samples, sampleRateHz)

    override fun isReady(): Boolean = spotter.isReady(stream)

    override fun decode() = spotter.decode(stream)

    /** A phrase was spotted: the engine's state is reset so the next hit needs new speech, not the same audio. */
    override fun heard(): Boolean {
        if (spotter.getResult(stream).keyword.isEmpty()) return false
        spotter.reset(stream)
        return true
    }

    override fun close() = stream.release()
}
