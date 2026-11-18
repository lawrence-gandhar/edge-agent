package com.personal.edgeagent.voice.sherpa

import java.io.File

private const val INT8 = "int8"
private const val ONNX = ".onnx"
private const val TOKENS_FILE = "tokens.txt"
private const val LEXICON_FILE = "lexicon.txt"
private const val PHONEME_DATA_DIR = "espeak-ng-data"

/**
 * The files of a VITS (Piper style) voice found in an imported bundle: the model, the token list, and the phonemiser
 * data folder the engine reads to turn words into sounds. Full precision is preferred when a bundle has both.
 */
data class SherpaTtsLayout(
    val model: File,
    val tokens: File,
    val phonemeData: File,
    /** Some voices ship a pronunciation list; empty when the bundle has none. */
    val lexicon: File?,
) {
    companion object {
        /** The layout of the voice in [folder], or null when a part is missing. */
        fun resolve(folder: File): SherpaTtsLayout? {
            val files = folder.listFiles().orEmpty().toList()
            val model = files.filter { it.isFile && it.name.endsWith(ONNX) }
                .minWithOrNull(compareBy({ INT8 in it.name }, { it.name }))
            val tokens = files.firstOrNull { it.isFile && it.name == TOKENS_FILE }
            val data = files.firstOrNull { it.isDirectory && it.name == PHONEME_DATA_DIR }
            if (model == null || tokens == null || data == null) return null
            return SherpaTtsLayout(model, tokens, data, files.firstOrNull { it.isFile && it.name == LEXICON_FILE })
        }
    }
}
