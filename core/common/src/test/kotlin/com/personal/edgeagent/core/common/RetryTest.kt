@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.personal.edgeagent.core.common

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RetryTest {
    @Test
    fun succeedsOnFirstAttemptWithoutDelay() = runTest {
        val value = withRetry(RetryPolicy()) { attempt -> "attempt-$attempt" }
        assertEquals("attempt-1", value)
        assertEquals(0, currentTime)
    }

    @Test
    fun retriesUntilSuccessWithExponentialBackoff() = runTest {
        val policy = RetryPolicy(maxAttempts = 3, initialDelayMillis = 100, factor = 2.0)
        val value = withRetry(policy) { attempt -> if (attempt < 3) error("fail") else "done" }
        assertEquals("done", value)
        assertEquals(100L + 200L, currentTime)
    }

    @Test
    fun givesUpAfterMaxAttempts() = runTest {
        var calls = 0
        val failure = runCatching {
            withRetry(RetryPolicy(maxAttempts = 2, initialDelayMillis = 1)) { calls++; error("x") }
        }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        assertEquals(2, calls)
    }

    @Test
    fun doesNotRetryNonRetryableFailures() = runTest {
        var calls = 0
        val failure = runCatching {
            withRetry(RetryPolicy(), isRetryable = { it !is IllegalArgumentException }) {
                calls++
                throw IllegalArgumentException("bad")
            }
        }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
        assertEquals(1, calls)
    }

    @Test
    fun neverRetriesCancellation() = runTest {
        var calls = 0
        val failure = runCatching { withRetry(RetryPolicy()) { calls++; throw CancellationException("c") } }
            .exceptionOrNull()
        assertTrue(failure is CancellationException)
        assertEquals(1, calls)
    }

    @Test
    fun policyRejectsZeroAttempts() {
        assertThrows(IllegalArgumentException::class.java) { RetryPolicy(maxAttempts = 0) }
    }
}
