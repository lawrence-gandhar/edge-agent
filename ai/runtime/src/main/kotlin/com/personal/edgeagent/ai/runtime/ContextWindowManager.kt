package com.personal.edgeagent.ai.runtime

/** Either a request that fits the model's window, or the reason it never can. */
sealed interface FitResult {
    data class Fits(val request: InferenceRequest, val droppedTurns: Int) : FitResult
    data class TooLarge(val reason: String) : FitResult
}

/**
 * Makes a request fit a model's context window: the system prompt, tool descriptions and the newest turn are
 * never dropped (if they do not fit, the request is refused); older turns are dropped oldest first.
 * Token counts are a conservative estimate (3.5 characters per token) because the providers expose no tokenizer.
 */
class ContextWindowManager(private val charsPerToken: Double = DEFAULT_CHARS_PER_TOKEN) {
    fun estimateTokens(text: String): Int = Math.ceil(text.length / charsPerToken).toInt()

    fun fit(request: InferenceRequest, windowTokens: Int): FitResult {
        val budget = windowTokens - request.maxOutputTokens
        val tools = request.tools.sumOf { estimateTokens(it.description + it.schema) }
        val fixed = estimateTokens(request.systemPrompt) + tools
        val newest = request.messages.lastOrNull()?.let { estimateTokens(it.text) } ?: 0
        val needed = fixed + newest
        return if (needed > budget) {
            FitResult.TooLarge("The system prompt and newest message need $needed tokens; $budget are available")
        } else {
            FitResult.Fits(keepNewest(request, budget - fixed), droppedTurns(request, budget - fixed))
        }
    }

    private fun keptCount(request: InferenceRequest, room: Int): Int {
        var used = 0
        var kept = 0
        for (turn in request.messages.asReversed()) {
            used += estimateTokens(turn.text)
            if (used > room && kept > 0) break
            kept++
        }
        return kept
    }

    private fun keepNewest(request: InferenceRequest, room: Int): InferenceRequest =
        request.copy(messages = request.messages.takeLast(keptCount(request, room)))

    private fun droppedTurns(request: InferenceRequest, room: Int): Int =
        request.messages.size - keptCount(request, room)

    private companion object {
        const val DEFAULT_CHARS_PER_TOKEN = 3.5
    }
}
