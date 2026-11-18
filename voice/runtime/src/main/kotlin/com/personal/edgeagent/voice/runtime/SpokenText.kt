package com.personal.edgeagent.voice.runtime

/**
 * Turns an answer written for the screen into sentences that are good to hear. A model answer may hold markup, links,
 * code or long numbers; none of those are read aloud (a link read letter by letter is noise, and a long number may be
 * private). The result is short enough that speaking never runs on.
 */
object SpokenText {
    const val MAX_CHARS = 600
    const val MAX_SENTENCE_CHARS = 280

    private val codeBlock = Regex("```[\\s\\S]*?```")
    private val markdownLink = Regex("\\[([^\\]]*)]\\([^)]*\\)")
    private val link = Regex("(https?://|www\\.)\\S+", RegexOption.IGNORE_CASE)
    private val longNumber = Regex("\\d[\\d\\s-]{7,}\\d")
    private val markup = Regex("[*_`#>~|\\[\\]{}<]+")
    private val bullet = Regex("(?m)^\\s*(?:[-+•]|\\d+[.)])\\s+")
    private val sentenceEnd = Regex("(?<=[.!?])\\s+|\\n+")
    private val spaces = Regex("\\s+")

    /** The sentences to say, in order. Empty when nothing sayable is left. */
    fun sentences(text: String): List<String> {
        val cleaned = clean(text)
        if (cleaned.isBlank()) return emptyList()
        return capped(cleaned.split(sentenceEnd).map { it.replace(spaces, " ").trim() }.filter { hasWords(it) })
            .flatMap(::shorten)
    }

    private fun clean(text: String): String = text
        .replace(codeBlock, " ")
        .replace(markdownLink, "$1")
        .replace(link, " ")
        .replace(longNumber, "a number")
        .replace(bullet, "")
        .replace(markup, " ")

    private fun hasWords(sentence: String) = sentence.any { it.isLetterOrDigit() }

    /** Keeps whole sentences up to [MAX_CHARS]; the first sentence is always kept so an answer is never silent. */
    private fun capped(sentences: List<String>): List<String> {
        var used = 0
        return sentences.filterIndexed { index, sentence ->
            used += sentence.length
            index == 0 || used <= MAX_CHARS
        }
    }

    /** A very long sentence is cut at a space so the voice can start sooner and breathe. */
    private fun shorten(sentence: String): List<String> {
        if (sentence.length <= MAX_SENTENCE_CHARS) return listOf(sentence)
        val cut = sentence.lastIndexOf(' ', MAX_SENTENCE_CHARS).takeIf { it > 0 } ?: MAX_SENTENCE_CHARS
        return listOf(sentence.substring(0, cut).trim()) + shorten(sentence.substring(cut).trim())
    }
}
