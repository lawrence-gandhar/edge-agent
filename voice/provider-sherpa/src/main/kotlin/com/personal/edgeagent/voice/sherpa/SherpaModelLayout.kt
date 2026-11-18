package com.personal.edgeagent.voice.sherpa

import java.io.File
import java.util.Properties

private const val INT8 = "int8"
private const val ONNX = ".onnx"
private const val TOKENS_FILE = "tokens.txt"
private const val MANIFEST_FILE = "asset.properties"
private const val MODEL_TYPE_KEY = "modelType"
private const val DECODING_KEY = "decodingMethod"
private const val DEFAULT_DECODING = "modified_beam_search"

/**
 * The files of a streaming transducer model (encoder, decoder, joiner and the token list) found in an imported bundle.
 * Bundles name them like `encoder-epoch-99-avg-1.onnx`. Full precision is preferred for every part: with the shipped
 * model the smaller int8 encoder lost whole utterances when speech began shortly after the start, so it is only used
 * when it is all a bundle has.
 */
data class SherpaModelLayout(
    val encoder: File,
    val decoder: File,
    val joiner: File,
    val tokens: File,
    /** The engine's name for the model family (for example `zipformer`), or empty to let the engine detect it. */
    val modelType: String = "",
    /**
     * How the engine searches for the best text. `modified_beam_search` is the default: with the shipped model it kept
     * the first words of an utterance that `greedy_search` lost when speech began soon after the start.
     */
    val decodingMethod: String = DEFAULT_DECODING,
) {
    companion object {
        /** The layout of the model in [folder], or null when a part is missing. */
        fun resolve(folder: File): SherpaModelLayout? {
            val files = folder.listFiles { file -> file.isFile }.orEmpty().toList()
            val parts = listOf(
                pick(files, "encoder"),
                pick(files, "decoder"),
                pick(files, "joiner"),
                files.firstOrNull { it.name == TOKENS_FILE },
            )
            if (parts.any { it == null }) return null
            val found = parts.requireNoNulls()
            val options = optionsOf(folder)
            return SherpaModelLayout(
                found.first(), found[1], found[2], found.last(),
                modelType = options.getProperty(MODEL_TYPE_KEY)?.trim().orEmpty(),
                decodingMethod = options.getProperty(DECODING_KEY)?.trim()?.ifEmpty { null } ?: DEFAULT_DECODING,
            )
        }

        /** Some models need to be told their family or search method; the bundle says so in `asset.properties`. */
        private fun optionsOf(folder: File): Properties = Properties().apply {
            File(folder, MANIFEST_FILE).takeIf { it.isFile }?.reader()?.use { load(it) }
        }

        private fun pick(files: List<File>, prefix: String): File? =
            files.filter { it.name.startsWith(prefix) && it.name.endsWith(ONNX) }
                .minWithOrNull(compareBy({ INT8 in it.name }, { it.name }))
    }
}
