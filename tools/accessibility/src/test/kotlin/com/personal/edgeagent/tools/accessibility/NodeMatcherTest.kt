package com.personal.edgeagent.tools.accessibility

import com.personal.edgeagent.core.testing.aNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NodeMatcherTest {
    private val matcher = NodeMatcher()

    private fun unique(result: MatchResult) = (result as MatchResult.Unique).node

    @Test
    fun exactIdBeatsExactTextAndPartial() {
        val nodes = listOf(
            aNode(0, text = "search", id = "com.app:id/other"),
            aNode(1, text = "Find", id = "com.app:id/search"),
            aNode(2, text = "Search settings"),
        )
        assertEquals(1, unique(matcher.match(nodes, "search")).index)
    }

    @Test
    fun fullResourceIdAlsoMatches() {
        val nodes = listOf(aNode(0, id = "com.app:id/search"), aNode(1, id = "com.app:id/search_bar"))
        assertEquals(0, unique(matcher.match(nodes, "com.app:id/search")).index)
    }

    @Test
    fun exactTextBeatsPartialText() {
        val nodes = listOf(aNode(0, text = "Wi-Fi settings"), aNode(1, text = "Wi-Fi"))
        assertEquals(1, unique(matcher.match(nodes, "wi-fi")).index)
    }

    @Test
    fun exactContentDescriptionIsUsedWhenTextDoesNotMatch() {
        val nodes = listOf(aNode(0, text = "x"), aNode(1, desc = "Navigate up"))
        assertEquals(1, unique(matcher.match(nodes, "navigate up")).index)
    }

    @Test
    fun partialMatchWorksOnlyWhenUnique() {
        val nodes = listOf(aNode(0, text = "Network & internet"), aNode(1, text = "Battery"))
        assertEquals(0, unique(matcher.match(nodes, "network")).index)
    }

    @Test
    fun aReadableLabelBeatsAnIdThatOnlyContainsTheWord() {
        val nodes = listOf(
            aNode(0, id = "app:id/mini_player_metadata"),
            aNode(1, desc = "Play KOI FARIYAAD"),
        )
        assertEquals(1, unique(NodeMatcher().match(nodes, "Play")).index)
    }

    @Test
    fun twoExactMatchesAreAmbiguousAndRejected() {
        val nodes = listOf(aNode(0, text = "OK"), aNode(1, text = "ok"))
        val result = matcher.match(nodes, "OK")
        assertTrue(result is MatchResult.Ambiguous)
        assertEquals(2, (result as MatchResult.Ambiguous).candidates.size)
    }

    @Test
    fun twoPartialMatchesAreAmbiguous() {
        val nodes = listOf(aNode(0, text = "Wi-Fi calling"), aNode(1, text = "Wi-Fi preferences"))
        assertTrue(matcher.match(nodes, "wi-fi") is MatchResult.Ambiguous)
    }

    @Test
    fun noMatchAndBlankQueryAreNotFound() {
        val nodes = listOf(aNode(0, text = "Battery"))
        assertEquals(MatchResult.NotFound, matcher.match(nodes, "camera"))
        assertEquals(MatchResult.NotFound, matcher.match(nodes, "   "))
    }

    @Test
    fun acceptFilterRestrictsCandidates() {
        val nodes = listOf(aNode(0, text = "Name"), aNode(1, text = "Name", editable = true))
        val result = matcher.match(nodes, "Name") { it.editable }
        assertEquals(1, unique(result).index)
    }

    @Test
    fun passwordFieldsAreNeverMatchable() {
        val nodes = listOf(aNode(0, text = "Password", password = true, editable = true))
        assertEquals(MatchResult.NotFound, matcher.match(nodes, "Password"))
    }
}
