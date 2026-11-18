package com.personal.edgeagent.tools.accessibility

import com.personal.edgeagent.domain.tools.UiNode

sealed interface MatchResult {
    data class Unique(val node: UiNode) : MatchResult
    data class Ambiguous(val candidates: List<UiNode>) : MatchResult
    data object NotFound : MatchResult
}

private typealias Tier = (UiNode, String) -> Boolean

/**
 * Finds the element a query refers to. Exact matches (id, then text, then content description) always win over
 * partial matches, and a tier with more than one hit is rejected as ambiguous instead of guessing.
 * Password fields are never matchable.
 */
class NodeMatcher {
    fun match(nodes: List<UiNode>, query: String, accept: (UiNode) -> Boolean = { true }): MatchResult {
        val wanted = query.trim()
        if (wanted.isEmpty()) return MatchResult.NotFound
        val candidates = nodes.filter { accept(it) && !it.password }
        return TIERS.firstNotNullOfOrNull { tier -> resultFor(candidates.filter { tier(it, wanted) }) }
            ?: MatchResult.NotFound
    }

    private fun resultFor(hits: List<UiNode>): MatchResult? = when (hits.size) {
        0 -> null
        1 -> MatchResult.Unique(hits.single())
        else -> MatchResult.Ambiguous(hits)
    }

    private companion object {
        val TIERS: List<Tier> = listOf(
            { node, query -> node.resourceId.equals(query, ignoreCase = true) || node.shortId.equals(query, true) },
            { node, query -> node.text?.trim().equals(query, ignoreCase = true) },
            { node, query -> node.contentDescription?.trim().equals(query, ignoreCase = true) },
            { node, query -> containsIgnoreCase(node, query) },
        )

        fun containsIgnoreCase(node: UiNode, query: String): Boolean =
            listOf(node.text, node.contentDescription, node.shortId)
                .any { it?.contains(query, ignoreCase = true) == true }
    }
}
