package com.personal.edgeagent.voice.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpokenTextTest {
    @Test
    fun plainSentencesAreSplitAtTheirEnds() {
        assertEquals(
            listOf("Your battery is at 80 percent.", "It is not charging."),
            SpokenText.sentences("Your battery is at 80 percent. It is not charging."),
        )
    }

    @Test
    fun markupIsNotReadAloud() {
        val said = SpokenText.sentences("## Result\n**Done**: opened `settings` and _saved_ it.")
        assertEquals(listOf("Result", "Done : opened settings and saved it."), said)
        assertTrue(said.none { it.contains("*") || it.contains("#") || it.contains("`") || it.contains("_") })
    }

    @Test
    fun linksAreDroppedButTheirTextIsKept() {
        val said = SpokenText.sentences("See [the guide](https://example.com/guide) or http://example.com/x for more.")
        assertEquals(listOf("See the guide or for more."), said)
        assertFalse(said.joinToString().contains("example"))
    }

    @Test
    fun codeBlocksAreSkipped() {
        val said = SpokenText.sentences("Here you go.\n```\nrm -rf /\n```\nThat is all.")
        assertEquals(listOf("Here you go.", "That is all."), said)
    }

    @Test
    fun longNumbersAreNotSpelledOut() {
        val said = SpokenText.sentences("Your card 4111 1111 1111 1111 and code 123456789012 are saved. Call 555 now.")
        assertEquals(listOf("Your card a number and code a number are saved.", "Call 555 now."), said)
    }

    @Test
    fun bulletsLoseTheirMarkers() {
        assertEquals(listOf("first thing", "second thing"), SpokenText.sentences("- first thing\n2. second thing"))
    }

    @Test
    fun aVeryLongAnswerIsCutAtWholeSentences() {
        val sentence = "This sentence is exactly fifty characters long ok."
        val said = SpokenText.sentences(List(100) { sentence }.joinToString(" "))
        assertTrue(said.sumOf { it.length } <= SpokenText.MAX_CHARS)
        assertTrue(said.all { it == sentence })
    }

    @Test
    fun aSingleHugeSentenceIsBrokenUpAtSpaces() {
        val said = SpokenText.sentences(List(200) { "word" }.joinToString(" "))
        assertTrue(said.size > 1)
        assertTrue(said.all { it.length <= SpokenText.MAX_SENTENCE_CHARS })
    }

    @Test
    fun nothingSayableGivesNothing() {
        assertEquals(emptyList<String>(), SpokenText.sentences(""))
        assertEquals(emptyList<String>(), SpokenText.sentences("   \n "))
        assertEquals(emptyList<String>(), SpokenText.sentences("```\ncode only\n```"))
        assertEquals(emptyList<String>(), SpokenText.sentences("*** --- ###"))
    }
}
