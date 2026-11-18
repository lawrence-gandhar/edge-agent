package com.personal.edgeagent.core.common

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** Exponential backoff policy. [maxAttempts] counts the first try. */
data class RetryPolicy(
    val maxAttempts: Int = DEFAULT_ATTEMPTS,
    val initialDelayMillis: Long = DEFAULT_INITIAL_DELAY_MILLIS,
    val factor: Double = DEFAULT_FACTOR,
) {
    init {
        require(maxAttempts >= 1) { "maxAttempts must be >= 1" }
    }

    fun delayBeforeAttempt(attempt: Int): Long {
        var next = initialDelayMillis.toDouble()
        repeat(attempt - 1) { next *= factor }
        return next.toLong()
    }

    companion object {
        const val DEFAULT_ATTEMPTS = 3
        const val DEFAULT_INITIAL_DELAY_MILLIS = 100L
        const val DEFAULT_FACTOR = 2.0
        val None = RetryPolicy(maxAttempts = 1)
    }
}

/**
 * The single retry loop (docs/CODING_STANDARDS.md section 1). Only failures accepted by [isRetryable] are
 * retried, and cancellation is never retried. [block] receives the 1-based attempt number.
 */
// Retrying must observe any failure type; non-retryable ones are rethrown immediately.
@Suppress("TooGenericExceptionCaught")
suspend fun <T> withRetry(
    policy: RetryPolicy,
    isRetryable: (Throwable) -> Boolean = { true },
    block: suspend (attempt: Int) -> T,
): T {
    var attempt = 1
    while (true) {
        try {
            return block(attempt)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (throwable: Throwable) {
            if (attempt >= policy.maxAttempts || !isRetryable(throwable)) throw throwable
            attempt++
            delay(policy.delayBeforeAttempt(attempt - 1))
        }
    }
}
