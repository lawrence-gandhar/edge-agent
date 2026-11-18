package com.personal.edgeagent.core.security

/** How consequential an on-screen action looks, from its label alone. */
enum class Sensitivity {
    /** Nothing consequential detected. */
    NONE,

    /** Sends, deletes or submits something: needs explicit human approval. */
    SENSITIVE,

    /** Money or account security: never automated, even with approval. */
    CRITICAL,
}

/**
 * The single place that decides whether a control's label (Pay, Delete, Send, ...) is consequential. Used by
 * accessibility automation now and by the risk classifier in Phase 3 (no second word list anywhere).
 * Matching is whole-word and case-insensitive; it deliberately over-blocks ("Payment methods") rather than
 * under-blocks.
 */
object SensitiveActionLexicon {
    private val criticalWords = setOf(
        "pay", "payment", "payments", "transfer", "purchase", "buy", "checkout", "withdraw", "donate", "subscribe",
    )
    private val criticalPhrases = listOf(
        "place order", "confirm order", "change password", "delete account", "factory reset", "erase all data",
    )
    private val sensitiveWords = setOf(
        "send", "delete", "remove", "submit", "erase", "post", "publish", "reset", "uninstall", "confirm",
    )

    fun classify(label: String?): Sensitivity {
        val normalized = label.orEmpty().lowercase()
        val words = normalized.split(NON_LETTERS).filter { it.isNotEmpty() }.toSet()
        return when {
            criticalPhrases.any { it in normalized } || words.any { it in criticalWords } -> Sensitivity.CRITICAL
            words.any { it in sensitiveWords } -> Sensitivity.SENSITIVE
            else -> Sensitivity.NONE
        }
    }

    private val NON_LETTERS = Regex("[^\\p{L}]+")
}
